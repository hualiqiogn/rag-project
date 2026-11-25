package com.qidianit.rag.ingest.doc;

import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.entity.KbDocument;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.errors.ErrorResponseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 文件读取器：按 kb_document 记录从 MinIO 拉取文件字节
 *
 * <p><b>只下载、不解析</b>——刻意切开的职责。解析归 {@link DocumentReaderStrategy} 策略链，
 * 本类若顺手把 Tika 塞进来，表面上省一次调用，实际会把策略链的优点抹平：
 * Markdown 按标题切、HTML 保留表格、PDF 记 page_count，Tika 全按纯文本抽，一律拿不到。
 * 管线的每一步（下载 → 解析 → 清洗 → 分块 → 向量化）各归各类，出问题时日志一眼能定位。
 *
 * <p><b>入参是 {@link KbDocument} 而不是裸的 objectKey</b>：本地上传的 {@code filePath}
 * 是 MinIO 对象 key，但采集入库（sourceType=2）的文档将来可能带 URL 或需要凭证，
 * 扩展点长在文档记录上，不在路径字符串上；空 {@code filePath} 这种"库里有行、
 * 内容没着落"的脏数据也在这里第一时间拦住。
 *
 * <p><b>返回 byte[] 而不是流</b>：下游策略的契约就是 byte[]（解析产物要进内存分块），
 * 而且能保证 getObject 的连接在 try-with-resources 里确定性关闭。流式返回把关闭责任
 * 推给调用方，异步管线一旦忘了关，MinIO 连接池会被占满。内存上限由上传侧
 * multipart 50MB 兜住，与 upload 的读法一致。
 *
 * @author 戴着假发的程序员
 */
@Component
public class FileResolver {

    private final MinioClient minioClient;

    /** 桶名与上传共用同一份配置：写和读必须指向同一个桶，拆成两项早晚改岔 */
    @Value("${rag.minio.bucket:rag-docs}")
    private String bucket;

    public FileResolver(MinioClient minioClient) {
        this.minioClient = minioClient;
    }

    /**
     * 拉取文档字节
     *
     * <p>file_path 有两种形态，按形态路由存储介质：
     * <ul>
     *   <li>本地上传 → MinIO 对象 key（如 {@code doc/1/uuid.html}），走 MinIO；</li>
     *   <li>采集入库（sourceType=2）→ {@link com.qidianit.rag.ingest.service.CrawlExecutor}
     *       落盘后的本地绝对路径（如 {@code D:\...\data\crawl\2-uuid.txt}），走本地磁盘。</li>
     * </ul>
     * 用"isRegularFile"判定：对象 key 是相对路径，绝不会命中磁盘上的真实文件；
     * 带盘符的绝对路径也绝不会是对象 key。不靠 sourceType 判断是为了让规则单一——
     * 存储介质只由路径本身决定，新增来源类型时不用回来改这里。
     *
     * @param document 待解析的文档记录，filePath 为 MinIO 对象 key 或本地绝对路径
     * @return 文件完整字节
     * @throws BizException 500：存储路径缺失 / 对象不存在（记录与存储不一致）/ 存储访问故障。
     *                      上层管线应 catch 后把文档置为 5 并记录原因，
     *                      而不是让整个异步任务崩掉——一篇坏文档不该拖死整批任务
     */
    public byte[] load(KbDocument document) {
        if (document == null || !StringUtils.hasText(document.getFilePath())) {
            throw new BizException(500, "文档缺少存储路径，无法解析：id="
                    + (document == null ? null : document.getId()));
        }
        String filePath = document.getFilePath();
        Path local = Paths.get(filePath);
        if (Files.isRegularFile(local)) {
            return readLocalFile(local);
        }
        return readMinioObject(filePath);
    }

    /** 采集落盘的本地文件：读不出来直接报错，不静默降级 */
    private byte[] readLocalFile(Path local) {
        try {
            return Files.readAllBytes(local);
        } catch (IOException e) {
            throw new BizException(500, "读取本地采集文件失败：" + local + "，原因：" + e.getMessage());
        }
    }

    private byte[] readMinioObject(String objectKey) {
        try (InputStream in = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket).object(objectKey).build());
             ByteArrayOutputStream out = new ByteArrayOutputStream(8 * 1024)) {
            in.transferTo(out);
            return out.toByteArray();
        } catch (ErrorResponseException e) {
            // MinIO 的错误要拆开看：NoSuchKey 是"库里有行、存储没对象"的一致性问题，
            // 其余（拒连、鉴权、桶没了）是基础设施故障，两种排查方向完全不同
            String code = e.errorResponse() == null ? "" : e.errorResponse().code();
            if ("NoSuchKey".equals(code)) {
                throw new BizException(500, "存储对象不存在（记录与存储不一致）：" + objectKey);
            }
            throw new BizException(500, "读取存储对象失败：" + e.getMessage());
        } catch (Exception e) {
            throw new BizException(500, "读取存储对象失败：" + e.getMessage());
        }
    }
}
