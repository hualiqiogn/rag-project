package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.entity.ChatSession;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.mapper.ChatMessageMapper;
import com.qidianit.rag.ai.service.ChatService;
import com.qidianit.rag.ai.service.RetrievalService;
import com.qidianit.rag.ai.service.SessionService;
import com.qidianit.rag.ai.support.AiChatGateway;
import com.qidianit.rag.ai.support.AiTrace;
import com.qidianit.rag.ai.support.PromptBuilder;
import com.qidianit.rag.ai.vo.ChatAnswerVO;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.ai.vo.TokenUsageVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 问答服务实现
 *
 * <p><b>整个流程没有 @Transactional，这是刻意的</b>：中间夹着一次几秒到几十秒的大模型调用，
 * 把它包进事务意味着数据库连接被占住几十秒——并发一上来连接池立刻见底，
 * 表现是"聊得越多人越卡"，而不是报错，极难定位。
 * 两次插入本身也不需要原子：用户消息先落（失败了也能在历史里看到问题），
 * 助手消息后落（成功或失败都记一条），会话统计最后更新。
 *
 * <p><b>召回为空时不调模型</b>：直接把"没找到"返回给用户，token 用量三项为 0。
 * 让模型在没有资料的情况下去"自由发挥"，是 RAG 里最不划算的一次调用——
 * 花了钱，还多了个编造答案的机会。
 *
 * <p><b>模型调用全部走 {@link AiChatGateway}</b>：这一层不再知道"用的是哪个模型"，
 * 只拿回实际答话的模型名写进消息表。降级链、记账都在网关里，业务侧不重复实现。
 *
 * @author 戴着假发的程序员
 */
@Service
public class ChatServiceImpl implements ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatServiceImpl.class);

    /** 消息状态：成功 */
    private static final int MSG_STATUS_SUCCESS = 0;

    /** 消息状态：失败 */
    private static final int MSG_STATUS_FAILED = 1;

    /** 角色：用户 */
    private static final String ROLE_USER = "user";

    /** 角色：助手 */
    private static final String ROLE_ASSISTANT = "assistant";

    /** 召回为空时的固定回答：说清"没找到"并给出下一步，而不是一句冷冰冰的"无结果" */
    private static final String NO_CONTEXT_ANSWER =
            "知识库中没有找到与这个问题相关的内容。\n\n"
                    + "可以换个说法或补充关键词再试一次，也可以先在「文档管理」里上传相关资料并完成入库。";

    private final SessionService sessionService;

    private final RetrievalService retrievalService;

    private final ChatMessageMapper chatMessageMapper;

    private final PromptBuilder promptBuilder;

    private final AiChatGateway chatGateway;

    /** 带最近几轮历史进 Prompt：多轮指代（"它""这个"）靠它才解得开 */
    @Value("${rag.chat.history-rounds:5}")
    private int historyRounds;

    public ChatServiceImpl(SessionService sessionService,
                           RetrievalService retrievalService,
                           ChatMessageMapper chatMessageMapper,
                           PromptBuilder promptBuilder,
                           AiChatGateway chatGateway) {
        this.sessionService = sessionService;
        this.retrievalService = retrievalService;
        this.chatMessageMapper = chatMessageMapper;
        this.promptBuilder = promptBuilder;
        this.chatGateway = chatGateway;
    }

    /**
     * 一次完整问答：负责链路 ID 的开启与清理
     *
     * <p>trace_id 在这里生成，是为了让"一次提问"成为记账的最小单位：
     * 这条链路上后面的向量化、生成各自落一行 ai_call_log，
     * 想算这次提问花了多少，按 trace_id 加总即可。
     *
     * <p>finally 里的清理不能省：线程是复用的，残留的 trace_id 会把
     * 两个不相干的提问算成同一条链路。
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @return 回答正文、引用列表、token 用量、耗时
     */
    @Override
    public ChatAnswerVO chat(ChatRequest request) {
        AiTrace.start();
        try {
            return doChat(request);
        } finally {
            AiTrace.clear();
        }
    }

    /**
     * 问答主流程
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @return 回答正文、引用列表、token 用量、耗时
     */
    private ChatAnswerVO doChat(ChatRequest request) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            // 网关没透传用户身份：要么 Token 过期，要么绕过了网关直连 8083
            throw new BizException(401, "未登录或登录已过期");
        }
        if (request.getQuestion() == null || request.getQuestion().isBlank()) {
            throw new BizException(400, "提问内容不能为空");
        }
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            throw new BizException(400, "会话 id 不能为空");
        }
        String question = request.getQuestion().trim();
        ChatSession session = sessionService.getBySessionId(request.getSessionId(), userId);

        long start = System.currentTimeMillis();
        // 历史必须在保存本轮提问之前取，否则本轮问题会出现两次：
        // 一次作为历史，一次作为 Prompt 的【问题】段
        List<ChatMessage> history = chatMessageMapper.listRecent(
                session.getSessionId(), userId, historyRounds * 2);

        // 用户消息先落库：生成失败时，历史里仍能看到"我问过什么"
        saveMessage(session.getSessionId(), userId, ROLE_USER, question,
                null, null, null, null, null);

        List<RetrievalChunkVO> chunks;
        String answer;
        TokenUsageVO usage;
        ChatResult chatResult;
        try {
            // 向量化 + 检索 + 生成统一收口：任何一步失败都要落一条失败消息，
            // 否则用户刷新后只看到自己的问题孤零零挂着，像是系统把回答吞了。
            // 取答案/usage 也在 try 里：模型返回体不完整时 getResult() 会是 null，
            // 这个 NPE 同样该落成"失败消息"，而不是把用户问题变成孤儿
            chunks = retrievalService.listRelevantChunk(question, request.getKbId());
            if (chunks.isEmpty()) {
                ChatAnswerVO answerVO = new ChatAnswerVO();
                answerVO.setAnswer(NO_CONTEXT_ANSWER);
                answerVO.setReferences(List.of());
                answerVO.setUsage(TokenUsageVO.empty());
                answerVO.setCostMillis(System.currentTimeMillis() - start);
                // usage 传 null：这一条压根没调模型，不该在消息上盖一个模型名
                saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT, NO_CONTEXT_ANSWER,
                        null, null, null, answerVO.getCostMillis(), MSG_STATUS_SUCCESS);
                updateSession(session, question);
                return answerVO;
            }
            Prompt prompt = promptBuilder.build(question, chunks, history);
            // 用户指定了模型就优先用，没指定就走场景默认；两种情况下失败都会自动降级
            chatResult = chatGateway.call(request.getModelId(), SceneTypeEnum.CHAT,
                    session.getSessionId(), prompt);
            ChatResponse response = chatResult.getResponse();
            answer = response.getResult().getOutput().getText();
            usage = toUsage(response.getMetadata().getUsage());
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - start;
            // 失败可能发生在链上任意一个模型，甚至一个都没调成功；
            // 这里不猜模型名，宁可留空也不写一个错的名字进统计
            String reason = "本次回答生成失败：" + e.getMessage();
            saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT, reason,
                    null, null, null, cost, MSG_STATUS_FAILED);
            updateSession(session, question);
            log.error("问答链路失败，sessionId={}", session.getSessionId(), e);
            // 业务异常（如向量化鉴权失败）原样抛出：里面已是人话，再包一层反而丢掉原因
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(500, "回答生成失败，请稍后重试");
        }

        long cost = System.currentTimeMillis() - start;

        List<ReferenceVO> references = new ArrayList<>(chunks.size());
        List<Long> chunkIds = new ArrayList<>(chunks.size());
        for (RetrievalChunkVO chunk : chunks) {
            ReferenceVO reference = new ReferenceVO();
            reference.setChunkId(chunk.getChunkId());
            reference.setDocId(chunk.getDocId());
            reference.setChunkIndex(chunk.getChunkIndex());
            reference.setContent(chunk.getContent());
            reference.setScore(chunk.getScore());
            references.add(reference);
            chunkIds.add(chunk.getChunkId());
        }

        // 助手消息带着这次命中的块 ID 落库——下次打开历史，引用卡片就靠它重建。
        // modelCode 用网关返回的实际值：降级之后答话的是备用模型，写配置里的名字是错的
        saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT, answer,
                chatResult.getModelCode(), usage, toChunkJson(chunkIds), cost, MSG_STATUS_SUCCESS);
        updateSession(session, question);

        ChatAnswerVO answerVO = new ChatAnswerVO();
        answerVO.setAnswer(answer);
        answerVO.setReferences(references);
        answerVO.setModelCode(chatResult.getModelCode());
        answerVO.setUsage(usage);
        answerVO.setCostMillis(cost);
        log.info("问答完成：sessionId={}，模型={}，命中 {} 块，tokens={}，耗时 {}ms",
                session.getSessionId(), chatResult.getModelCode(), chunks.size(),
                usage.getTotalTokens(), cost);
        return answerVO;
    }

    /**
     * 更新会话统计；首轮同时把标题从"新会话"改成提问摘要
     *
     * @param session  会话实体
     * @param question 用户提问
     */
    private void updateSession(ChatSession session, String question) {
        boolean firstRound = session.getMessageCount() == null || session.getMessageCount() == 0;
        sessionService.updateAfterMessage(session, firstRound ? SessionServiceImpl.buildTitle(question) : null);
    }

    /**
     * 落一条消息
     *
     * @param sessionId  会话业务 ID
     * @param userId     当前用户
     * @param role       user / assistant
     * @param content    正文
     * @param modelCode  实际调用的模型名；用户消息、兜底消息、失败消息传 null
     * @param usage      token 用量；无模型调用时传 null
     * @param chunkJson  命中块 ID 的 JSON；无引用传 null
     * @param costTime   耗时（毫秒）；用户消息传 null
     * @param msgStatus  0 成功 1 失败；用户消息传 null（库里有默认值 0）
     */
    private void saveMessage(String sessionId, Long userId, String role, String content,
                             String modelCode, TokenUsageVO usage, String chunkJson,
                             Long costTime, Integer msgStatus) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId);
        message.setUserId(userId);
        message.setMsgRole(role);
        message.setContent(content);
        message.setRetrievedChunks(chunkJson);
        message.setCostTime(costTime);
        message.setMsgStatus(msgStatus == null ? MSG_STATUS_SUCCESS : msgStatus);
        if (usage != null) {
            message.setModelCode(modelCode);
            message.setPromptTokens(usage.getPromptTokens());
            message.setCompletionTokens(usage.getCompletionTokens());
            message.setTotalTokens(usage.getTotalTokens());
        }
        chatMessageMapper.saveMessage(message);
    }

    /**
     * 模型用量转 VO
     *
     * <p>模型没返回 usage 时给 0 而不是 null：前端要按"三项全 0"判断是否调用了模型，
     * null 会让判断逻辑多一层空指针风险。
     *
     * @param usage 模型返回的用量，可能为 null
     * @return 用量 VO
     */
    private TokenUsageVO toUsage(Usage usage) {
        if (usage == null) {
            return TokenUsageVO.empty();
        }
        TokenUsageVO vo = new TokenUsageVO();
        vo.setPromptTokens(usage.getPromptTokens() == null ? 0 : usage.getPromptTokens());
        vo.setCompletionTokens(usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens());
        vo.setTotalTokens(usage.getTotalTokens() == null ? 0 : usage.getTotalTokens());
        return vo;
    }

    /**
     * 块 ID 列表转 JSON 数组字符串
     *
     * <p>手工拼而不是 ObjectMapper：元素是 Long，没有转义问题，拼出来的就是
     * {@code [101,205]}，省一次序列化开销，也不会因为异常把主流程打断。
     *
     * @param chunkIds 块 ID 列表
     * @return JSON 数组字符串
     */
    private String toChunkJson(List<Long> chunkIds) {
        StringBuilder builder = new StringBuilder(chunkIds.size() * 8);
        builder.append('[');
        for (int i = 0; i < chunkIds.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(chunkIds.get(i));
        }
        builder.append(']');
        return builder.toString();
    }
}
