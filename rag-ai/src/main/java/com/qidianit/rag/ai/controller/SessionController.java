package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.SessionService;
import com.qidianit.rag.ai.vo.MessageVO;
import com.qidianit.rag.ai.vo.SessionVO;
import com.qidianit.rag.common.exception.BizException;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 会话接口
 *
 * <p>路径挂 {@code /ai/sessions}：网关 {@code /api/ai/**} StripPrefix=1 后，
 * 前端访问的是 {@code /api/ai/sessions}，下游保留 {@code /ai} 前缀。
 *
 * <p><b>会话 ID 用 UUID 不用自增主键</b>：自增 ID 可以被遍历，
 * 改个数字就能请求别人的会话；UUID 猜不出来，越权从源头堵掉。
 * 而每个查询又都带上 {@code user_id}，两道防线。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/sessions")
public class SessionController {

    /** 会话列表默认条数：侧栏一屏放得下，多了也没人翻 */
    private static final int DEFAULT_SESSION_LIMIT = 50;

    /** 历史消息默认条数：够翻完一次长对话，再多前端也会卡 */
    private static final int DEFAULT_MESSAGE_LIMIT = 200;

    private final SessionService sessionService;

    public SessionController(SessionService sessionService) {
        this.sessionService = sessionService;
    }

    /**
     * 新建会话
     *
     * <p>用 POST 且没有请求体：这是"创建资源"，语义上必须有副作用，
     * 不能做成 GET（会被浏览器预取、被代理缓存）。
     *
     * @return 新建的会话
     */
    @PostMapping
    public R<SessionVO> create() {
        return R.ok(sessionService.create(currentUserId()));
    }

    /**
     * 会话列表
     *
     * @param limit 最多条数，默认 50
     * @return 会话列表，按最后消息时间倒序
     */
    @GetMapping
    public R<List<SessionVO>> list(@RequestParam(defaultValue = "50") int limit) {
        return R.ok(sessionService.list(currentUserId(), limit == 0 ? DEFAULT_SESSION_LIMIT : limit));
    }

    /**
     * 会话历史消息
     *
     * @param sessionId 会话业务 ID
     * @param limit     最多条数，默认 200
     * @return 消息列表，按时间正序；助手消息带引用卡片
     */
    @GetMapping("/{sessionId}/messages")
    public R<List<MessageVO>> listMessage(@PathVariable String sessionId,
                                          @RequestParam(defaultValue = "200") int limit) {
        return R.ok(sessionService.listMessage(sessionId, currentUserId(),
                limit == 0 ? DEFAULT_MESSAGE_LIMIT : limit));
    }

    /**
     * 删除会话（逻辑删除）
     *
     * @param sessionId 会话业务 ID
     * @return 无数据
     */
    @DeleteMapping("/{sessionId}")
    public R<Void> remove(@PathVariable String sessionId) {
        sessionService.remove(sessionId, currentUserId());
        return R.ok();
    }

    /**
     * 取当前登录用户
     *
     * <p>身份由网关透传，Service 层还会再判一次；这里提前挡是为了不让
     * "userId 为 null" 一路传到 SQL，变成查不到数据的空结果。
     *
     * @return 用户主键
     */
    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录或登录已过期");
        }
        return userId;
    }
}
