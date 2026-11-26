package com.qidianit.rag.ai.controller;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.AdminChatService;
import com.qidianit.rag.ai.vo.AdminMessageVO;
import com.qidianit.rag.ai.vo.AdminSessionVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话/消息管理端接口（只读）
 *
 * <p>路径挂 {@code /ai/admin/chat}：网关 {@code /api/ai/**} StripPrefix=1 后，
 * 前端访问 {@code /api/ai/admin/chat/**}。与用户侧 {@code /ai/sessions} 的
 * 根本区别是 <b>跨用户</b>——管理员复盘全库会话与消息，不做归属校验。
 * 正因为跨用户，服务端必须自己验管理员角色：前端路由 meta 只管菜单显隐，
 * 挡不住直接调接口的人。网关 JWT 验签后透传 X-Roles，这里读它做兜底。
 *
 * <p>只读：管理场景里"改别人的会话/消息"是审计红线，不提供任何写接口。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/admin/chat")
public class AdminChatController {

    /** 页码上限收敛：防爬虫翻到几十万页拖库 */
    private static final long MAX_PAGE_NUM = 10000L;

    /** 每页条数上限收敛：与分页插件 maxLimit=200 双保险 */
    private static final long MAX_PAGE_SIZE = 100L;

    private final AdminChatService adminChatService;

    public AdminChatController(AdminChatService adminChatService) {
        this.adminChatService = adminChatService;
    }

    /**
     * 分页查全部用户的会话
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数，默认 10
     * @param keyword  标题或会话 ID 模糊匹配，可空
     * @param userId   按用户过滤，可空
     * @param deleted  删除状态：0 未删 1 已删，空不过滤
     * @return 分页结果
     */
    @GetMapping("/sessions")
    public R<IPage<AdminSessionVO>> sessions(@RequestParam(defaultValue = "1") long pageNum,
                                             @RequestParam(defaultValue = "10") long pageSize,
                                             @RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) Long userId,
                                             @RequestParam(required = false) Integer deleted) {
        requireAdmin();
        return R.ok(adminChatService.pageSession(
                clamp(pageNum, MAX_PAGE_NUM), clamp(pageSize, MAX_PAGE_SIZE),
                keyword, userId, deleted));
    }

    /**
     * 分页查消息明细（含意图/审核状态/反馈聚合）
     *
     * @param pageNum   页码，从 1 开始
     * @param pageSize  每页条数，默认 10
     * @param sessionId 会话业务 ID 精确匹配，可空
     * @param userId    按用户过滤，可空
     * @param msgRole   角色过滤：user / assistant / system，可空
     * @param intent    意图过滤：kb_qa / chitchat / oos / clarify，可空
     * @return 分页结果
     */
    @GetMapping("/messages")
    public R<IPage<AdminMessageVO>> messages(@RequestParam(defaultValue = "1") long pageNum,
                                             @RequestParam(defaultValue = "10") long pageSize,
                                             @RequestParam(required = false) String sessionId,
                                             @RequestParam(required = false) Long userId,
                                             @RequestParam(required = false) String msgRole,
                                             @RequestParam(required = false) String intent) {
        requireAdmin();
        return R.ok(adminChatService.pageMessage(
                clamp(pageNum, MAX_PAGE_NUM), clamp(pageSize, MAX_PAGE_SIZE),
                sessionId, userId, msgRole, intent));
    }

    /**
     * 管理端接口的服务端鉴权
     *
     * <p>403 而不是 401：身份是有效的（网关已验签），只是角色不够。
     * 401 会触发前端拦截器清 token 跳登录页，对"普通用户点了不该点的接口"
     * 是错误反馈——他登录状态没问题，只是没权限。
     */
    private void requireAdmin() {
        if (!UserContext.isAdmin()) {
            throw new BizException(403, "无权限访问管理端数据");
        }
    }

    /**
     * 收敛分页参数
     *
     * @param value 原始值
     * @param max   上限
     * @return 不小于 1 且不大于 max 的值
     */
    private long clamp(long value, long max) {
        if (value < 1) {
            return 1;
        }
        return Math.min(value, max);
    }
}
