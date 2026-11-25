package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.entity.ChatSession;
import com.qidianit.rag.ai.vo.MessageVO;
import com.qidianit.rag.ai.vo.SessionVO;

import java.util.List;

/**
 * 会话服务
 *
 * <p>所有方法都吃 {@code userId}：会话是私人数据，"按 ID 查"必须同时"按人查"，
 * 否则换个 sessionId 就能读别人的对话。
 *
 * @author 戴着假发的程序员
 */
public interface SessionService {

    /**
     * 新建会话
     *
     * <p>建的时候不写标题（用"新会话"占位），等首轮提问再取前 20 字改名——
     * 空会话没有内容可取名，让用户先起名只会多点一次"取消"。
     *
     * @param userId 当前登录用户
     * @return 新建的会话，含 UUID 与创建时间
     */
    SessionVO create(Long userId);

    /**
     * 会话列表，按最后消息时间倒序
     *
     * @param userId 当前登录用户
     * @param limit  最多条数
     * @return 会话列表；无会话时为空列表
     */
    List<SessionVO> list(Long userId, int limit);

    /**
     * 会话历史消息
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @param limit     最多条数
     * @return 消息列表，按时间正序；助手消息带引用卡片
     */
    List<MessageVO> listMessage(String sessionId, Long userId, int limit);

    /**
     * 删除会话（逻辑删除）
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     */
    void remove(String sessionId, Long userId);

    /**
     * 取会话并校验归属
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @return 会话实体
     * @throws com.qidianit.rag.common.exception.BizException 404 会话不存在或不属于当前用户
     */
    ChatSession getBySessionId(String sessionId, Long userId);

    /**
     * 一问一答后更新会话统计（消息数 +2、最后消息时间、首轮标题）
     *
     * @param session   会话实体
     * @param firstTitle 首轮提问生成的标题；非首轮传 null
     */
    void updateAfterMessage(ChatSession session, String firstTitle);
}
