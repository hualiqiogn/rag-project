package com.qidianit.rag.ai.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.ai.entity.ChatFeedback;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.entity.ChatSession;
import com.qidianit.rag.ai.mapper.ChatFeedbackMapper;
import com.qidianit.rag.ai.mapper.ChatMessageMapper;
import com.qidianit.rag.ai.mapper.ChatSessionMapper;
import com.qidianit.rag.ai.service.RetrievalService;
import com.qidianit.rag.ai.service.SessionService;
import com.qidianit.rag.ai.vo.MessageVO;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.SessionVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 会话服务实现
 *
 * <p>历史消息的引用卡片是"两库拼出来的"：消息本体在 MySQL，块正文在 PG。
 * 做法是先按 {@code retrieved_chunks} 收集本页所有块 ID，<b>一次</b> in 查询回 PG 取回，
 * 再按每条消息自己的顺序拼引用——10 条消息 30 个块只发 1 次 SQL，不是 30 次。
 *
 * @author 戴着假发的程序员
 */
@Service
public class SessionServiceImpl implements SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionServiceImpl.class);

    /** 会话默认标题，首轮提问后会被替换 */
    private static final String DEFAULT_TITLE = "新会话";

    /** 标题取提问的前 N 个字，太长侧栏放不下 */
    private static final int TITLE_MAX_LENGTH = 20;

    /** 列表条数上限：前端传 1000 也别真查 1000 条 */
    private static final int MAX_LIST_LIMIT = 200;

    private final ChatSessionMapper chatSessionMapper;

    private final ChatMessageMapper chatMessageMapper;

    private final ChatFeedbackMapper chatFeedbackMapper;

    private final RetrievalService retrievalService;

    private final ObjectMapper objectMapper;

    public SessionServiceImpl(ChatSessionMapper chatSessionMapper,
                              ChatMessageMapper chatMessageMapper,
                              ChatFeedbackMapper chatFeedbackMapper,
                              RetrievalService retrievalService,
                              ObjectMapper objectMapper) {
        this.chatSessionMapper = chatSessionMapper;
        this.chatMessageMapper = chatMessageMapper;
        this.chatFeedbackMapper = chatFeedbackMapper;
        this.retrievalService = retrievalService;
        this.objectMapper = objectMapper;
    }

    /**
     * 新建会话
     *
     * @param userId 当前登录用户
     * @return 新建的会话
     */
    @Override
    public SessionVO create(Long userId) {
        ChatSession session = new ChatSession();
        // 去掉 UUID 里的横线：32 位，比 36 位短，放进 URL 和日志都清爽
        session.setSessionId(UUID.randomUUID().toString().replace("-", ""));
        session.setUserId(userId);
        session.setTitle(DEFAULT_TITLE);
        session.setCreateBy(userId);
        chatSessionMapper.saveSession(session);
        // 回查一次拿数据库生成的 create_time：直接 new LocalDateTime 会和库里的时间差几毫秒，
        // 前端拿它排序时会出现"刚建的会话排第二"
        return toSessionVO(chatSessionMapper.getBySessionIdAndUser(session.getSessionId(), userId));
    }

    /**
     * 会话列表
     *
     * @param userId 当前登录用户
     * @param limit  最多条数
     * @return 会话列表
     */
    @Override
    public List<SessionVO> list(Long userId, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), MAX_LIST_LIMIT);
        List<ChatSession> sessions = chatSessionMapper.listByUserId(userId, safeLimit);
        List<SessionVO> result = new ArrayList<>(sessions.size());
        for (ChatSession session : sessions) {
            result.add(toSessionVO(session));
        }
        return result;
    }

    /**
     * 会话历史消息
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @param limit     最多条数
     * @return 消息列表，按时间正序
     */
    @Override
    public List<MessageVO> listMessage(String sessionId, Long userId, int limit) {
        // 先校验归属：别人拿着你的 sessionId 来查，这里要 404，而不是返回空列表——
        // 空列表会让人以为是"这个会话刚好没消息"，404 才说得清
        getBySessionId(sessionId, userId);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_LIST_LIMIT);
        List<ChatMessage> messages = chatMessageMapper.listRecent(sessionId, userId, safeLimit);

        List<Long> allChunkIds = new ArrayList<>();
        Map<Long, List<Long>> chunkIdsOfMessage = new HashMap<>(messages.size());
        for (ChatMessage message : messages) {
            List<Long> chunkIds = parseChunkIds(message.getRetrievedChunks());
            if (!chunkIds.isEmpty()) {
                chunkIdsOfMessage.put(message.getId(), chunkIds);
                allChunkIds.addAll(chunkIds);
            }
        }
        // 一次批量回查 PG，再按每条消息的编号顺序还原
        Map<Long, ReferenceVO> referenceMap = new HashMap<>(allChunkIds.size());
        for (ReferenceVO reference : retrievalService.listReference(allChunkIds)) {
            referenceMap.put(reference.getChunkId(), reference);
        }

        List<MessageVO> result = new ArrayList<>(messages.size());
        // 当前用户对这批消息的反馈，一次 in 查询批量取：历史回显"已反馈"状态，
        // 逐条查的话 200 条消息就是 200 次 SQL
        Map<Long, ChatFeedback> feedbackMap = new HashMap<>(messages.size());
        List<Long> feedbackMessageIds = new ArrayList<>(messages.size());
        for (ChatMessage message : messages) {
            if ("assistant".equals(message.getMsgRole())) {
                feedbackMessageIds.add(message.getId());
            }
        }
        if (!feedbackMessageIds.isEmpty()) {
            for (ChatFeedback feedback : chatFeedbackMapper.listByUserAndMessageIds(userId, feedbackMessageIds)) {
                feedbackMap.put(feedback.getMessageId(), feedback);
            }
        }
        for (ChatMessage message : messages) {
            MessageVO vo = toMessageVO(message);
            List<Long> chunkIds = chunkIdsOfMessage.get(message.getId());
            if (chunkIds != null) {
                List<ReferenceVO> references = new ArrayList<>(chunkIds.size());
                for (Long chunkId : chunkIds) {
                    ReferenceVO reference = referenceMap.get(chunkId);
                    if (reference != null) {
                        references.add(reference);
                    }
                }
                vo.setReferences(references);
            }
            ChatFeedback feedback = feedbackMap.get(message.getId());
            if (feedback != null) {
                vo.setMyFeedback(feedback.getRating());
                vo.setMyFeedbackReason(feedback.getReason());
            }
            result.add(vo);
        }
        return result;
    }

    /**
     * 删除会话（逻辑删除）
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     */
    @Override
    public void remove(String sessionId, Long userId) {
        int rows = chatSessionMapper.removeBySessionIdAndUser(sessionId, userId);
        if (rows == 0) {
            throw new BizException(404, "会话不存在或已被删除");
        }
    }

    /**
     * 取会话并校验归属
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @return 会话实体
     */
    @Override
    public ChatSession getBySessionId(String sessionId, Long userId) {
        ChatSession session = chatSessionMapper.getBySessionIdAndUser(sessionId, userId);
        if (session == null) {
            throw new BizException(404, "会话不存在或已被删除");
        }
        return session;
    }

    /**
     * 一问一答后更新会话统计
     *
     * @param session    会话实体
     * @param firstTitle 首轮提问生成的标题；非首轮传 null
     */
    @Override
    public void updateAfterMessage(ChatSession session, String firstTitle) {
        chatSessionMapper.updateAfterMessage(session.getSessionId(), session.getUserId(),
                firstTitle, LocalDateTime.now());
    }

    /**
     * 取首轮提问生成会话标题
     *
     * @param question 用户提问
     * @return 截断到 20 字的标题
     */
    public static String buildTitle(String question) {
        if (question == null || question.isBlank()) {
            return DEFAULT_TITLE;
        }
        String trimmed = question.trim().replaceAll("\\s+", " ");
        return trimmed.length() <= TITLE_MAX_LENGTH ? trimmed : trimmed.substring(0, TITLE_MAX_LENGTH);
    }

    /**
     * 解析 retrieved_chunks 里的块 ID 数组
     *
     * @param json 形如 {@code [101,205]} 的 JSON；允许为 null
     * @return 块 ID 列表；解析失败返回空列表（一条脏消息不该让整段历史打不开）
     */
    private List<Long> parseChunkIds(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<Long> ids = objectMapper.readValue(json, new TypeReference<List<Long>>() {
            });
            return ids == null ? List.of() : ids;
        } catch (Exception e) {
            log.warn("retrieved_chunks 解析失败，按无引用处理：{}", json);
            return List.of();
        }
    }

    /**
     * 实体转会话 VO
     *
     * @param session 会话实体
     * @return 会话 VO
     */
    private SessionVO toSessionVO(ChatSession session) {
        SessionVO vo = new SessionVO();
        vo.setSessionId(session.getSessionId());
        vo.setTitle(session.getTitle());
        vo.setLastMessageTime(session.getLastMessageTime());
        vo.setCreateTime(session.getCreateTime());
        return vo;
    }

    /**
     * 实体转消息 VO（不含引用，引用由调用方补）
     *
     * @param message 消息实体
     * @return 消息 VO
     */
    private MessageVO toMessageVO(ChatMessage message) {
        MessageVO vo = new MessageVO();
        vo.setId(message.getId());
        vo.setRole(message.getMsgRole());
        vo.setContent(message.getContent());
        vo.setModelCode(message.getModelCode());
        vo.setPromptTokens(message.getPromptTokens());
        vo.setCompletionTokens(message.getCompletionTokens());
        vo.setTotalTokens(message.getTotalTokens());
        vo.setCostTime(message.getCostTime());
        vo.setMsgStatus(message.getMsgStatus());
        vo.setIntent(message.getIntent());
        vo.setRewrittenQuery(message.getRewrittenQuery());
        vo.setAuditStatus(message.getAuditStatus());
        vo.setAuditReason(message.getAuditReason());
        vo.setCreateTime(message.getCreateTime());
        return vo;
    }
}
