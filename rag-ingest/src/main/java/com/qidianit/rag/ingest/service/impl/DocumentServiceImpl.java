package com.qidianit.rag.ingest.service.impl;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.ingest.entity.KbDocument;
import com.qidianit.rag.ingest.enums.DocStatusEnum;
import com.qidianit.rag.ingest.interceptor.UserContext;
import com.qidianit.rag.ingest.mapper.KbDocumentMapper;
import com.qidianit.rag.ingest.mapper.KbKnowledgeMapper;
import com.qidianit.rag.ingest.service.DocumentIndexPipelineService;
import com.qidianit.rag.ingest.service.DocumentService;
import com.qidianit.rag.ingest.vo.DocProgressVO;
import com.qidianit.rag.ingest.vo.DocumentVO;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * 文档服务实现：查询 + 上传
 *
 * <p>查询部分唯一值得解释的是 <b>"先校验库、再查文档"的顺序</b>：
 * 反过来查也能查出数据（kb_document 里仍然留着那些行），但前端拿到的是一屏文档
 * 配一个空的面包屑，用户会以为是页面没刷新。先校验库能把这个歧义消灭在源头。
 *
 * <p>上传部分的顺序是 <b>先写 MinIO、再插库</b>，理由不是"看起来顺"，而是失败代价不同：
 * 对象存储写失败时业务还没开始，直接报错，库里干干净净；
 * 反过来先插库再传文件，一旦传失败，留下的是一条 status=0 但永远解析不了的记录，
 * 管线会一遍遍捡起来重试，错误信息还指向"文件不存在"。
 *
 * <p>不做 {@code deleted} 过滤是刻意的：过滤写在 XML 的 where 里。
 * 逻辑删除是 MyBatis-Plus 对自建方法的能力，手写 SQL 不会自动加，
 * 靠 Service 记着传参数迟早会漏，写进 SQL 才是唯一可靠的落点。
 *
 * <p>方法上不挂 {@code @Transactional}：上传只有一条 insert，本身是原子的；
 * 而 MinIO 的写入不受数据库事务管理，加上注解会让人误以为文件写入也能回滚。
 * 真正的失败补偿靠显式调用 {@link #removeQuietly}。
 *
 * @author 戴着假发的程序员
 */
@Slf4j
@Service
public class DocumentServiceImpl implements DocumentService {

    /** 单页上限：与 MybatisPlusConfig 里分页插件的 maxLimit 对齐 */
    private static final long MAX_PAGE_SIZE = 200;

    /** 文档状态：0 待处理。索引管线落地后收拢成 DocStatusEnum */
    private static final int STATUS_PENDING = 0;

    /** 文档来源：1 本地上传。与采集（2）区分，别硬编码到调用处 */
    private static final int SOURCE_TYPE_UPLOAD = 1;

    private final KbDocumentMapper docMapper;
    private final KbKnowledgeMapper kbMapper;
    private final MinioClient minioClient;
    private final DocumentIndexPipelineService indexPipeline;

    /** 目标桶名，与 Nacos 的 rag.minio.bucket 同源 */
    @Value("${rag.minio.bucket:rag-docs}")
    private String bucket;

    /**
     * 上传扩展名白名单，与 Nacos 的 rag.ingest.allowed-ext 同源
     *
     * <p>这是唯一的安全边界：前端那份同名名单只是体验（早点提示用户），
     * curl、Postman、脚本都不经过前端，.exe 之类的文件必须在这里被挡下，
     * 不能入库、更不能进解析管线。默认值只是本地裸起时的兜底，生产以 Nacos 为准。
     */
    @Value("${rag.ingest.allowed-ext:pdf,docx,md,txt,html}")
    private List<String> allowedExts;

    public DocumentServiceImpl(KbDocumentMapper docMapper,
                               KbKnowledgeMapper kbMapper,
                               MinioClient minioClient,
                               DocumentIndexPipelineService indexPipeline) {
        this.docMapper = docMapper;
        this.kbMapper = kbMapper;
        this.minioClient = minioClient;
        this.indexPipeline = indexPipeline;
    }

    @Override
    public PageResult<DocumentVO> page(Long kbId, long pageNum, long pageSize,
                                       String docName, Integer status) {
        if (kbId == null) {
            throw new BizException(400, "知识库 id 不能为空");
        }
        // 复用知识库模块已有的存在性校验，不另写一条 count：
        // 同一个判断出现两份，改语义时必然只改一处
        if (kbMapper.countById(kbId) == 0) {
            throw new BizException(404, "知识库不存在或已被删除");
        }

        long num = Math.max(pageNum, 1);
        long size = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);

        // 空白串统一按"不过滤"处理：前端搜索框清空后常常提交的是空字符串，
        // 若当成有效条件去匹配 ilike '%%'，全表模糊匹配一次，白白拖慢查询
        String kw = StringUtils.hasText(docName) ? docName.trim() : null;

        Page<DocumentVO> page = new Page<>(num, size);
        IPage<DocumentVO> result = docMapper.selectVoPage(page, kbId, kw, status);
        return new PageResult<>(result.getCurrent(), result.getSize(),
                result.getTotal(), result.getRecords());
    }

    @Override
    public DocumentVO detail(Long id) {
        DocumentVO vo = docMapper.selectVoById(id);
        if (vo == null) {
            throw new BizException(404, "文档不存在或已被删除");
        }
        return vo;
    }

    @Override
    public DocumentVO upload(Long kbId, MultipartFile file) {
        // ① 库先校验：库不存在就没必要把几十兆的文件读进内存
        requireKbExists(kbId);
        if (file == null || file.isEmpty()) {
            throw new BizException(400, "上传文件不能为空");
        }

        // ② 扩展名与字节。字节只读一次：MultipartFile 的流不保证可重复读，
        //    后面算 MD5 和写 MinIO 用的都是这同一份数组
        String ext = extractExt(file.getOriginalFilename());
        if (!StringUtils.hasText(ext)) {
            throw new BizException(400, "无法识别文件类型，文件名需带扩展名");
        }
        // 白名单校验放在读内容之前：坏文件连字节都不读，省一次内存拷贝。
        // 转小写后的 ext 与配置侧的小写白名单比对，.PDF 不会被误杀
        if (!allowedExts.contains(ext)) {
            throw new BizException(400, "不支持的文件类型：" + ext);
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException(500, "读取上传文件失败：" + e.getMessage());
        }
        String md5 = DigestUtils.md5DigestAsHex(bytes);

        // ③ 秒传判定：同库同 MD5 未删除文档已存在，不传 MinIO、不插库。
        //    但只有"已完成"才是真秒传：命中失败/卡在中间态的旧记录，
        //    以前直接 dedup 返回，用户以为文件已存在，实际 forever 不可检索。
        //    这里重置为待处理并重新入队，正文 key 由 MD5 决定，不用重传。
        DocumentVO exist = docMapper.getByMd5(kbId, md5);
        if (exist != null) {
            if (exist.getStatus() == null
                    || exist.getStatus() != DocStatusEnum.COMPLETED.getCode()) {
                docMapper.resetForReindex(exist.getId());
                try {
                    indexPipeline.submit(exist.getId());
                } catch (Exception e) {
                    log.warn("秒传命中未完成文档，自动重建入队失败：docId={}，{}",
                            exist.getId(), e.getMessage());
                }
                exist.setStatus(STATUS_PENDING);
                exist.setChunkCount(0);
                exist.setErrorMsg(null);
            }
            exist.setDedup(true);
            return exist;
        }

        // ④ 传 MinIO。对象 key 用 知识库/日期/MD5.扩展名：
        //    同内容天然同 key（配合秒传），按日期分目录好排查，
        //    key 里不含原始文件名，避免中文和特殊字符在 URL 上出问题
        String objectKey = "kb/" + kbId + "/" + LocalDate.now() + "/" + md5 + "." + ext;
        String contentType = StringUtils.hasText(file.getContentType())
                ? file.getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;
        try {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception e) {
            // 连不上、桶不存在、配额满都到这。把原因带出去，别只给一句"存储失败"
            throw new BizException(500, "文件存储失败：" + e.getMessage());
        }

        // ⑤ 落库：status=0 待处理，解析/分块/向量化交给后面的异步管线
        KbDocument doc = new KbDocument();
        doc.setKbId(kbId);
        doc.setDocName(file.getOriginalFilename());
        doc.setDocType(ext);
        doc.setFilePath(objectKey);
        doc.setFileSize((long) bytes.length);
        doc.setFileMd5(md5);
        doc.setStatus(STATUS_PENDING);
        doc.setChunkCount(0);
        doc.setSourceType(SOURCE_TYPE_UPLOAD);
        // 身份来自网关验签后透传的头，前端传不了，也伪造不了
        doc.setCreateBy(UserContext.getUserId());
        doc.setUpdateBy(UserContext.getUserId());
        try {
            docMapper.insertDoc(doc);
        } catch (RuntimeException e) {
            // 文件已经在桶里了，插库失败就补偿删掉，别留没人引用的孤儿对象
            removeQuietly(objectKey);
            throw new BizException(500, "文档入库失败：" + e.getMessage());
        }

        // 冗余计数 +1，与采集侧对称。失败只记日志不补偿：
        // doc_count 是展示用的冗余列，不值得为它把一次成功的上传判成失败，
        // 更不能触发上面的 removeQuietly 把已经落好的文件删掉
        try {
            docMapper.incrementDocCount(kbId);
        } catch (RuntimeException e) {
            log.warn("doc_count 自增失败, kbId={}, docId={}", kbId, doc.getId(), e);
        }

        // ⑥ 回查组装响应：kbName / createTime 由查询补齐。
        //    手工 new 一个 VO 再逐字段抄一遍，早晚和查询口径对不上
        DocumentVO vo = docMapper.selectVoById(doc.getId());
        if (vo == null) {
            throw new BizException(500, "文档已入库但回查失败，请刷新列表");
        }
        vo.setDedup(false);
        return vo;
    }

    /**
     * 单次最多查多少条进度
     *
     * <p>正常调用是"当前页那 10~50 条"，200 已经是很宽的上限。设这个上限不是防前端
     * （前端不会这么干），是防有人手工拼 URL 扫库：一条 {@code in (...)} 里塞 10 万个 id，
     * PG 的解析开销和网络包都会失控。超出的部分直接丢弃而不是报错——
     * 轮询接口不该因为"多问了几个"就失败。
     */
    private static final int MAX_PROGRESS_BATCH = 200;

    @Override
    public List<DocProgressVO> progress(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        // 去 null、去重、截断：ids 来自 query string，什么都可能有。
        // 去重顺带让 PG 的 in 列表变短，重复 id 本来也只会返回一行
        List<Long> cleanIds = ids.stream()
                .filter(id -> id != null && id > 0)
                .distinct()
                .limit(MAX_PROGRESS_BATCH)
                .toList();
        if (cleanIds.isEmpty()) {
            return List.of();
        }

        List<DocProgressVO> list = docMapper.listProgressByIds(cleanIds);
        // statusName / progress 在 Java 里算，不写进 SQL 的 case when：
        // 这两个值是状态机的语义，改一次（比如把 3 的权重从 80 调到 70）不该动 SQL
        for (DocProgressVO vo : list) {
            DocStatusEnum status = DocStatusEnum.of(vo.getStatus());
            vo.setStatusName(status.getLabel());
            vo.setProgress(status.getProgress());
        }
        return list;
    }

    /**
     * 取文件名后缀并转小写
     *
     * <p>{@code dot} 判断用 {@code <= 0} 而不是 {@code == -1}：以点开头的隐藏文件
     * （如 {@code .gitignore}）最后一个点在第 0 位，按扩展名取会得到 {@code gitignore}，
     * 把配置文件名当成类型显然是错的。末尾是点的情况也一并挡掉。
     *
     * <p>转小写是因为同一类型可能有多种写法（{@code .PDF} / {@code .Pdf}），
     * doc_type 要保持可比，否则按类型筛选会漏。
     *
     * @param fileName 原始文件名，可为 null
     * @return 小写扩展名，无法识别时返回空串
     */
    private String extractExt(String fileName) {
        if (!StringUtils.hasText(fileName)) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot <= 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 知识库必须存在且未删除
     *
     * <p>为什么不是"不存在就返回空列表"：文档页是从知识库列表点进来的，
     * 用的都是当时那一行的 id。如果这个 id 查不到库，说明库已经被删、
     * 或者链接是手工拼的。此时返回空列表，页面会显示"暂无文档"，
     * 用户会去检查是不是没上传成功——排查方向从一开始就是错的。
     *
     * <p>注意这里统计的是 {@code kb_knowledge} 本身的行数，不是库下文档数。
     * 用文档数判断会把"刚建好还没传文件的库"误判成不存在，
     * 结果就是第一个文件永远传不上去。
     *
     * @param kbId 知识库主键
     */
    private void requireKbExists(Long kbId) {
        if (kbId == null) {
            throw new BizException(400, "知识库 id 不能为空");
        }
        if (kbMapper.countById(kbId) == 0) {
            throw new BizException(404, "知识库不存在或已被删除");
        }
    }

    /**
     * 尽力删除一个对象，失败只记日志
     *
     * <p>补偿动作本身不该再抛异常：调用它的时候主流程已经在抛错了，
     * 再抛一个只会把真正的失败原因盖掉，日志里看到的是删文件失败而不是入库失败。
     *
     * @param objectKey 对象 key
     */
    private void removeQuietly(String objectKey) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
        } catch (Exception e) {
            log.warn("清理孤儿对象失败, bucket={}, objectKey={}", bucket, objectKey, e);
        }
    }
}
