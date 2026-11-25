package com.qidianit.rag.ingest.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import com.qidianit.rag.ingest.service.DocumentIndexPipelineService;
import com.qidianit.rag.ingest.service.DocumentIndexService;
import com.qidianit.rag.ingest.service.DocumentService;
import com.qidianit.rag.ingest.vo.ChunkVO;
import com.qidianit.rag.ingest.vo.DocProgressVO;
import com.qidianit.rag.ingest.vo.DocumentVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;

/**
 * 文档接口：查询 + 上传
 *
 * <p>上传只产生 kb_document 里一行 status=0 的记录，解析与向量化由异步管线接管，
 * 所以这个接口是快的——它不等任何处理完成，返回时文件已在对象存储、记录已在库里。
 *
 * <p>{@code kbId} 写成 {@code required = false} 是刻意的：缺参时 Spring 抛
 * {@code MissingServletRequestParameterException}，落到全局兜底处理器变成
 * 一句"系统繁忙"，排查的人根本想不到是少传了个参数。这里自己收下再报 400，
 * 提示能直接说明缺的是什么。文件参数同理。
 *
 * <p>权限点：查询沿用 {@code kb:doc:list}；上传用 {@code kb:doc:upload}
 * （菜单 200301，已存在），"能看文档"和"能灌文档"是两种能力，不能混用一个点。
 *
 * @author 戴着假发的程序员
 */
@Slf4j
@RestController
@RequestMapping("/ingest/document")
public class DocumentController {

    private final DocumentService documentService;

    private final DocumentIndexService documentIndexService;

    private final DocumentIndexPipelineService documentIndexPipelineService;

    public DocumentController(DocumentService documentService,
                              DocumentIndexService documentIndexService,
                              DocumentIndexPipelineService documentIndexPipelineService) {
        this.documentService = documentService;
        this.documentIndexService = documentIndexService;
        this.documentIndexPipelineService = documentIndexPipelineService;
    }

    /**
     * 文档分页列表
     *
     * @param kbId     所属知识库主键，必传；库不存在时返回 404
     * @param docName  文档名称模糊匹配，不区分大小写；为空不过滤
     * @param status   文档状态 0~5，为 null 时不过滤（前端"全部"就是传空）
     * @param pageNum  页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10，服务端上限 200
     * @return 分页结果，按创建时间倒序、同秒内按 id 倒序
     */
    @GetMapping("/page")
    public R<PageResult<DocumentVO>> page(@RequestParam(required = false) Long kbId,
                                          @RequestParam(required = false) String docName,
                                          @RequestParam(required = false) Integer status,
                                          @RequestParam(defaultValue = "1") long pageNum,
                                          @RequestParam(defaultValue = "10") long pageSize) {
        if (kbId == null) {
            throw new BizException(400, "知识库 id 不能为空");
        }
        return R.ok(documentService.page(kbId, pageNum, pageSize, docName, status));
    }

    /**
     * 文档详情
     *
     * <p>返回值里没有 {@code file_path}：存储对象 key 不该出现在浏览器里。
     *
     * @param id 文档主键
     * @return 文档详情，含所属知识库名称；不存在或已删除时返回 404
     */
    @GetMapping("/{id}")
    public R<DocumentVO> detail(@PathVariable Long id) {
        return R.ok(documentService.detail(id));
    }

    /**
     * 上传文档
     *
     * <p>产物是 kb_document 里一行 status=0 的记录，处理交给异步管线。
     * 同库内内容相同的文件重复上传不会报错，返回老记录并带 {@code dedup=true}，
     * 前端据此提示"该文件已存在"。
     *
     * @param kbId 目标知识库主键
     * @param file 上传文件，multipart 表单；大小上限 50MB，由 multipart 配置约束
     * @return 新建或命中的文档
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<DocumentVO> upload(@RequestParam(required = false) Long kbId,
                                @RequestParam(value = "file", required = false) MultipartFile file) {
        return R.ok(documentService.upload(kbId, file));
    }

    /**
     * 批量查处理进度（前端轮询）
     *
     * <p>入参是逗号分隔的 id：{@code /progress?ids=1,2,3}。
     *
     * <p><b>为什么用 String 接再自己拆，而不是直接声明 {@code List<Long>}</b>：声明成 List 时，
     * 传一个 {@code ids=abc} 会让 Spring 在参数绑定阶段抛类型转换异常，落到全局兜底分支变成
     * 一句用户看不懂、也定位不到问题的报错。自己拆就能"坏的那几个跳过"，
     * 轮询这种高频接口尤其不该因为一个脏参数整页报错。
     *
     * <p><b>路径不能写成 {@code /{id}/progress}</b>：轮询是"一次问当前页所有文档"，
     * 按篇问会把一页 10 条变成 10 个请求。
     *
     * <p>与 {@code /{id}} 的匹配优先级：Spring 的路径匹配中字面量优先于路径变量，
     * 所以 {@code /progress} 不会被 {@code /{id}} 吃掉。
     *
     * @param ids 逗号分隔的文档 id，允许为空
     * @return 进度列表，只含仍存在且未删除的文档
     */
    @GetMapping("/progress")
    public R<List<DocProgressVO>> progress(@RequestParam(required = false) String ids) {
        return R.ok(documentService.progress(parseIds(ids)));
    }

    /**
     * 触发文档入库（异步）
     *
     * <p>用 POST 而不是 GET：这是<b>写操作</b>（会改状态、写分块、调外部向量接口），
     * GET 在语义上必须幂等、可被浏览器/代理缓存或预取——把入库做成 GET，
     * 一次页面预渲染就可能把整库文档重跑一遍。
     *
     * <p>接口立即返回，不做同步等待：一篇 30 页 PDF 的完整管线要几十秒到几分钟，
     * 让 HTTP 请求挂着等，等于把浏览器超时、网关超时、线程占用三件事一起赌。
     * 前端拿 200 后改为轮询 {@code /progress}。
     *
     * @param id 文档主键
     * @return 无数据，表示任务已入队
     */
    @PostMapping("/{id}/index")
    public R<Void> startIndex(@PathVariable Long id) {
        documentIndexPipelineService.submit(id);
        return R.ok();
    }

    /**
     * 人工重试（仅失败态可用）
     *
     * <p>只把状态从 5 重置为 0 并清掉残留块，不自动重新入队：重试是"让它可以被再次处理"，
     * 是否立刻再跑由前端决定（用户在列表里点「入库」）。混在一起会让"点重试"
     * 变成不可预期的大动作。
     *
     * @param id 文档主键
     * @return 无数据，表示已重置为待处理
     */
    @PostMapping("/{id}/retry")
    public R<Void> retryIndex(@PathVariable Long id) {
        documentIndexService.resetForRetry(id);
        return R.ok();
    }

    /**
     * 分块预览
     *
     * <p>不含向量：1024 维 float 展开约 10KB/块，前端拿到数字串做不了任何有意义的事。
     *
     * @param id 文档主键
     * @return 分块列表，按块序号升序；未入库的文档返回空列表
     */
    @GetMapping("/{id}/chunks")
    public R<List<ChunkVO>> listChunks(@PathVariable Long id) {
        return R.ok(documentIndexService.listChunks(id));
    }

    /**
     * 把逗号分隔的 id 串解析成集合
     *
     * <p>非法片段直接跳过而不是整体报错：轮询接口的可用性比"严格校验"重要，
     * 一个脏 id 不该让整页文档都拿不到进度。
     *
     * @param ids 逗号分隔的 id 串，允许 null / 空串
     * @return id 集合，解析不出任何有效 id 时返回空列表
     */
    private List<Long> parseIds(String ids) {
        if (ids == null || ids.isBlank()) {
            return List.of();
        }
        List<Long> result = new ArrayList<>();
        for (String piece : ids.split(",")) {
            String trimmed = piece.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                result.add(Long.parseLong(trimmed));
            } catch (NumberFormatException e) {
                // 跳过脏参数：见方法注释
                log.warn("忽略非法的文档 id：{}", trimmed);
            }
        }
        return result;
    }
}
