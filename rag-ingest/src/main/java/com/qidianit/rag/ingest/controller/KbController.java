package com.qidianit.rag.ingest.controller;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import com.qidianit.rag.ingest.dto.KbKnowledgeRequest;
import com.qidianit.rag.ingest.service.KbKnowledgeService;
import com.qidianit.rag.ingest.service.KbQueryService;
import com.qidianit.rag.ingest.vo.KbKnowledgeVO;
import com.qidianit.rag.ingest.vo.KbOptionVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识库接口
 *
 * <p>一个 Controller 挂两类职责，靠路径区分：
 * <ul>
 *   <li>{@code GET /ingest/kb/options}：采集任务表单的知识库下拉（只读，启用中的库）；</li>
 *   <li>{@code /ingest/kb/page|POST|PUT|DELETE}：知识库管理页的增删改查。</li>
 * </ul>
 *
 * <p>权限点与 sys_menu.perms 一一对应，后端只做"有没有登录"的判断，
 * 具体到按钮级（kb:kb:add / kb:kb:edit / kb:kb:remove）由网关鉴权和前端 hasPerm 控制——
 * 两边读的是同一份菜单数据，不在这里硬编码角色名。
 *
 * <p>操作人一律由实现类从 {@code UserContext} 取（网关注入的 X-User-Id），
 * 接口签名里看不到 userId，也就不存在"前端伪造操作人"的可能。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ingest/kb")
public class KbController {

    private final KbQueryService kbQueryService;
    private final KbKnowledgeService kbKnowledgeService;

    public KbController(KbQueryService kbQueryService, KbKnowledgeService kbKnowledgeService) {
        this.kbQueryService = kbQueryService;
        this.kbKnowledgeService = kbKnowledgeService;
    }

    /**
     * 知识库下拉（采集任务表单用）
     *
     * @return 启用中、未删除的知识库，只含 id / kbName / kbCode
     */
    @GetMapping("/options")
    public R<List<KbOptionVO>> options() {
        return R.ok(kbQueryService.options());
    }

    /**
     * 知识库分页列表
     *
     * @param pageNum  页码，从 1 开始，默认 1
     * @param pageSize 每页条数，默认 10，服务端上限 200
     * @param keyword  模糊匹配名称或编码，可空
     * @param status   0正常 1停用，可空表示全部
     * @return 分页结果，按 id 倒序
     */
    @GetMapping("/page")
    public R<PageResult<KbKnowledgeVO>> page(@RequestParam(defaultValue = "1") long pageNum,
                                             @RequestParam(defaultValue = "10") long pageSize,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) Integer status) {
        return R.ok(kbKnowledgeService.page(pageNum, pageSize, keyword, status));
    }

    /**
     * 新增知识库
     *
     * @param req 新增请求：名称、编码、描述、模型、维度、分块参数、状态
     * @return 新知识库主键
     */
    @PostMapping
    public R<Long> create(@RequestBody @Valid KbKnowledgeRequest req) {
        return R.ok(kbKnowledgeService.create(req));
    }

    /**
     * 编辑知识库
     *
     * <p>路径里没有 id，id 在请求体里——这是与项目其他编辑接口不同的地方。
     * 这里显式校验一次，避免 body 漏传 id 时落到 {@code selectVoById(null)} 上，
     * 变成一句语义含糊的 404。
     *
     * @param req 编辑请求，必须带 id
     * @return 空返回体
     */
    @PutMapping
    public R<Void> update(@RequestBody @Valid KbKnowledgeRequest req) {
        if (req.getId() == null) {
            throw new BizException(400, "缺少知识库 id");
        }
        kbKnowledgeService.update(req.getId(), req);
        return R.ok();
    }

    /**
     * 删除知识库（逻辑删除）
     *
     * <p>库内还有未删除文档时返回 409，前端把后端提示原样弹出来即可。
     *
     * @param id 知识库主键
     * @return 空返回体
     */
    @DeleteMapping("/{id}")
    public R<Void> remove(@PathVariable Long id) {
        kbKnowledgeService.remove(id);
        return R.ok();
    }
}
