package com.qidianit.rag.ai.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qidianit.rag.ai.dto.AuditResult;
import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.dto.IntentResult;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.entity.ChatSession;
import com.qidianit.rag.ai.enums.IntentType;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.mapper.ChatMessageMapper;
import com.qidianit.rag.ai.service.ChatService;
import com.qidianit.rag.ai.service.ModelSceneService;
import com.qidianit.rag.ai.service.QuotaService;
import com.qidianit.rag.ai.service.RetrievalService;
import com.qidianit.rag.ai.service.SessionService;
import com.qidianit.rag.ai.support.AiChatGateway;
import com.qidianit.rag.ai.support.AiTrace;
import com.qidianit.rag.ai.support.AnswerAuditor;
import com.qidianit.rag.ai.support.IntentClassifier;
import com.qidianit.rag.ai.support.PromptBuilder;
import com.qidianit.rag.ai.support.QueryRewriter;
import com.qidianit.rag.ai.vo.ChatAnswerVO;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import com.qidianit.rag.ai.vo.RetrievalResult;
import com.qidianit.rag.ai.vo.RetrievalTraceVO;
import com.qidianit.rag.ai.vo.TokenUsageVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 问答服务实现：同步与流式两条链路，共享同一套分流与检索
 *
 * <p><b>整个流程没有 @Transactional，这是刻意的</b>：中间夹着一次几秒到几十秒的大模型调用，
 * 把它包进事务意味着数据库连接被占住几十秒——并发一上来连接池立刻见底，
 * 表现是"聊得越多人越卡"，而不是报错，极难定位。
 *
 * <p><b>两条链路一个入口</b>：{@link #prepareContext} 把同步版 chat() 的
 * 前置步骤（取历史 → 落用户消息 → 意图识别 → 澄清/闲聊分流 → 改写 → 检索 → 拼 Prompt）
 * 原样收口，同步与流式都调它。抽它的唯一目的：改一处两边生效，
 * 不存在"流式版忘了改写"这种 bug。澄清与兜底的落库也收在里面，
 * 调用方只剩"组装 VO"或"推 done 事件"，落库只写一处，两条链路不可能不一致。
 *
 * <p><b>四个意图分支，只有 kb_qa 走完整 RAG</b>（见 {@link IntentClassifier}）：
 * 澄清不检索不生成，反问一句就返回；闲聊/超范围不检索但生成；
 * 知识库问答才花向量化 + 检索 + 生成三次调用的钱。
 *
 * <p><b>检索用改写句、生成用原句</b>：向量化只看单句，代词不补全就是噪声；
 * 而生成模型手里有完整历史，它自己知道"它"指什么，塞改写版反而容易答偏。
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

    /** 消息状态：生成中断（流式中途停止/断连，半截答案照常落库） */
    private static final int MSG_STATUS_INTERRUPTED = 2;

    /** 审核状态：通过 */
    private static final int AUDIT_STATUS_PASS = 1;

    /** 审核状态：部分超出（放行但提示） */
    private static final int AUDIT_STATUS_PARTIAL = 2;

    /** 审核状态：未通过（重写也没救回来，放行带标记） */
    private static final int AUDIT_STATUS_FAILED = 3;

    /** 角色：用户 */
    private static final String ROLE_USER = "user";

    /** 角色：助手 */
    private static final String ROLE_ASSISTANT = "assistant";

    /** 召回为空时的固定回答：说清"没找到"并给出下一步，而不是一句冷冰冰的"无结果" */
    private static final String NO_CONTEXT_ANSWER =
            "知识库中没有找到与这个问题相关的内容。\n\n"
                    + "可以换个说法或补充关键词再试一次，也可以先在「文档管理」里上传相关资料并完成入库。";

    /** 检索服务异常时的固定回答：与"没找到"区分开——前者换问法没用，等一会才有用 */
    private static final String RETRIEVAL_ERROR_ANSWER = "检索服务暂时不可用，请稍后重试。";

    private final SessionService sessionService;

    private final ModelSceneService sceneService;

    private final RetrievalService retrievalService;

    private final ChatMessageMapper chatMessageMapper;

    private final PromptBuilder promptBuilder;

    private final AiChatGateway chatGateway;

    private final IntentClassifier intentClassifier;

    private final QueryRewriter queryRewriter;

    /** 答案审核器：L1 引用校验 + L2 模型裁判，只审知识问答 */
    private final AnswerAuditor auditor;

    /** SSE 事件载荷序列化 */
    private final ObjectMapper objectMapper;

    /** 用量配额：问答入口拦截，超限 429 */
    private final QuotaService quotaService;

    /** 带最近几轮历史进 Prompt：多轮指代（"它""这个"）靠它才解得开 */
    @Value("${rag.chat.history-rounds:5}")
    private int historyRounds;

    public ChatServiceImpl(SessionService sessionService,
                           ModelSceneService sceneService,
                           RetrievalService retrievalService,
                           ChatMessageMapper chatMessageMapper,
                           PromptBuilder promptBuilder,
                           AiChatGateway chatGateway,
                           IntentClassifier intentClassifier,
                           QueryRewriter queryRewriter,
                           AnswerAuditor auditor,
                           ObjectMapper objectMapper,
                           QuotaService quotaService) {
        this.sessionService = sessionService;
        this.sceneService = sceneService;
        this.retrievalService = retrievalService;
        this.chatMessageMapper = chatMessageMapper;
        this.promptBuilder = promptBuilder;
        this.chatGateway = chatGateway;
        this.intentClassifier = intentClassifier;
        this.queryRewriter = queryRewriter;
        this.auditor = auditor;
        this.quotaService = quotaService;
        this.objectMapper = objectMapper;
    }

    /**
     * 同步与流式共享的上下文：prepareContext 的产物
     *
     * <p>prompt 为 null 且 presetAnswer 非 null = 澄清/兜底路径（答案已落库，
     * 调用方只组装 VO / 推 done 事件）；prompt 非 null = 需要调模型生成。
     *
     * <p>modelId 不在 ctx 里：它是传给网关的请求参数，不是检索上下文的一部分；
     * 实际用哪个模型（降级后可能变）要从响应里拿。
     *
     * @param sessionId      会话业务 ID
     * @param session        会话实体（updateSession 要用它统计消息数）
     * @param question       用户提问原句
     * @param intentCode     意图编码
     * @param prompt         组装好的 Prompt；澄清/兜底路径为 null
     * @param references     引用列表；只有 kb_qa 非空
     * @param chunkIds       命中块 ID（落库 retrieved_chunks）
     * @param rewrittenQuery 改写后用于检索的问题；未改写为 null
     * @param presetAnswer   预置答案（澄清反问 / 兜底话术），已落库；需要生成时为 null
     * @param aiMsg          预置答案的消息实体（带回消息 ID 给 VO）；需要生成时为 null
     * @param clarifyOptions 澄清候选；只有 clarify 意图非空
     * @param trace          检索过程描述；非 kb_qa 为 null
     */
    private record PreparedContext(
            String sessionId,
            ChatSession session,
            String question,
            String intentCode,
            Prompt prompt,
            List<ReferenceVO> references,
            List<Long> chunkIds,
            String rewrittenQuery,
            String presetAnswer,
            ChatMessage aiMsg,
            List<String> clarifyOptions,
            RetrievalTraceVO trace) {
    }

    /**
     * 同步问答：请求挂到模型返回为止
     *
     * <p>trace_id 在这里生成，是为了让"一次提问"成为记账的最小单位：
     * 这条链路上意图识别、向量化、生成各自落一行 ai_call_log，
     * 想算这次提问花了多少，按 trace_id 加总即可。finally 清理不能省：
     * 线程是复用的，残留的 trace_id 会把两个不相干的提问算成同一条链路。
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @return 回答正文、引用列表、token 用量、耗时、意图与改写信息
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
     * 同步主流程：prepareContext →（预置答案直返 / 调模型生成 + 审核 + 落库）
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @return 回答 VO
     */
    private ChatAnswerVO doChat(ChatRequest request) {
        Long userId = requireUserId();
        String question = requireQuestion(request);
        requireSessionId(request);
        long start = System.currentTimeMillis();

        PreparedContext ctx = prepareContext(request.getSessionId(), userId, question,
                request.getKbId(), request.getModelId());

        // 澄清反问 / 兜底话术：prepareContext 里已经落库，这里只组装 VO
        if (ctx.presetAnswer() != null) {
            ChatAnswerVO answerVO = buildAnswer(ctx.presetAnswer(), List.of(), TokenUsageVO.empty(),
                    System.currentTimeMillis() - start, null, ctx.intentCode(), ctx.rewrittenQuery());
            if (IntentType.CLARIFY.getCode().equals(ctx.intentCode())) {
                answerVO.setClarify(ctx.presetAnswer());
                answerVO.setClarifyOptions(ctx.clarifyOptions());
            }
            answerVO.setAuditStatus(AUDIT_STATUS_PASS);
            if (ctx.aiMsg() != null) {
                answerVO.setMessageId(ctx.aiMsg().getId());
            }
            return answerVO;
        }

        // 生成（同步一次拿全）。闲聊/超范围与 kb_qa 统一走这里——
        // 原来平行的 chatWithoutRetrieval 旁路已删，少一条路径就少一处漏改
        ChatResult chatResult;
        try {
            // 降级在 gateway 里做完了：modelId 非空时先试用户选的，失败仍会回到场景链
            chatResult = chatGateway.call(request.getModelId(), SceneTypeEnum.CHAT,
                    ctx.sessionId(), ctx.prompt());
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - start;
            // 失败可能发生在链上任意一个模型，甚至一个都没调成功；
            // 这里不猜模型名，宁可留空也不写一个错的名字进统计
            saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT,
                    "本次回答生成失败：" + e.getMessage(),
                    null, null, null, cost, MSG_STATUS_FAILED, ctx.intentCode(), ctx.rewrittenQuery());
            updateSession(ctx.session(), question);
            log.error("问答生成失败，sessionId={}", ctx.sessionId(), e);
            // 业务异常（如模型鉴权失败）原样抛出：里面已是人话，再包一层反而丢掉原因
            if (e instanceof BizException bizException) {
                throw bizException;
            }
            throw new BizException(500, "回答生成失败，请稍后重试");
        }
        ChatResponse response = chatResult.getResponse();
        String answer = response.getResult().getOutput().getText();
        TokenUsageVO usage = toUsage(response.getMetadata().getUsage());
        if (answer == null || answer.isBlank()) {
            long cost = System.currentTimeMillis() - start;
            saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT, "本次回答生成失败：模型返回为空",
                    null, null, null, cost, MSG_STATUS_FAILED, ctx.intentCode(), ctx.rewrittenQuery());
            updateSession(ctx.session(), question);
            throw new BizException(500, "回答生成失败，请稍后重试");
        }

        long cost = System.currentTimeMillis() - start;

        // 审核（只审 kb_qa：闲聊/超范围没有"资料"可对照，审核无意义）。
        // 重写用的生成逻辑和主回答一致（同模型选择、同场景），审核意见点名将模型拉回正轨；
        // 重写本身也走 gateway，token 在 ai_call_log 里自动多记一笔，成本透明
        AuditResult audit = null;
        if (IntentType.KB_QA.getCode().equals(ctx.intentCode())) {
            try {
                audit = auditor.auditAndFix(ctx.sessionId(), question, answer, ctx.references(),
                        fixMessages -> chatGateway.call(request.getModelId(), SceneTypeEnum.CHAT,
                                ctx.sessionId(), new Prompt(fixMessages)));
                answer = audit.getAnswer();
                if (audit.isFixed()) {
                    log.info("审核重写生效：sessionId={}，verdict={}，problem={}",
                            ctx.sessionId(), audit.getVerdict(), audit.getProblem());
                }
            } catch (Exception e) {
                // 与流式链路一致：审核是增强，不是业务前置条件。
                // 重写模型全挂时不能把已经生成好的答案变成 500——
                // 记 warn 后按原答案交付，审计缺口由日志兜底。
                log.warn("同步审核失败，按原答案交付：sessionId={}，{}", ctx.sessionId(), e.getMessage());
            }
        }

        // 助手消息带着这次命中的块 ID 落库——下次打开历史，引用卡片就靠它重建。
        // modelCode 用网关返回的实际值：降级之后答话的是备用模型，写配置里的名字是错的。
        // 注意：审核重写过的话，落库的 answer 必须是新答案（上面已经替换）
        ChatMessage saved = saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT, answer,
                chatResult.getModelCode(), usage, toChunkJson(ctx.chunkIds()), cost, MSG_STATUS_SUCCESS,
                ctx.intentCode(), ctx.rewrittenQuery(), audit);
        updateSession(ctx.session(), question);

        log.info("问答完成：sessionId={}，模型={}，命中 {} 块，tokens={}，耗时 {}ms，intent={}",
                ctx.sessionId(), chatResult.getModelCode(), ctx.chunkIds().size(),
                usage.getTotalTokens(), cost, ctx.intentCode());
        ChatAnswerVO answerVO = buildAnswer(answer, ctx.references(), usage, cost,
                chatResult.getModelCode(), ctx.intentCode(), ctx.rewrittenQuery());
        // 审核结果透出：auditStatus=1 前端静默；2/3 才显示警告。没走审核的路径保持 null
        if (audit != null) {
            answerVO.setAuditStatus(toAuditStatus(audit.getVerdict()));
            answerVO.setAuditReason(audit.getProblem());
        }
        // 消息 ID 带给前端：用户看完答案马上点赞/点踩时直接用，不用重拉历史
        answerVO.setMessageId(saved.getId());
        return answerVO;
    }

    /**
     * 流式问答：在调用线程阻塞执行，逐块往 emitter 推事件
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @param userId  当前登录用户（控制器线程解析好传入，异步线程里 ThreadLocal 是空的）
     * @param emitter 已创建的 SseEmitter
     */
    @Override
    public void streamChat(ChatRequest request, Long userId, SseEmitter emitter) {
        AiTrace.start();
        // SSE 跑在 sseExecutor 线程，网关注入的 ThreadLocal 不会自动跟过来。
        // 控制器已解析好 userId 并传进来，这里写回上下文，让下游 AiChatGateway /
        // RetrievalService 里的 UserContext.getUserId() 记账落到正确的人头上；
        // 线程池线程会复用，finally 里必须清理，否则身份会串给下一个请求。
        UserContext.set(userId, null);
        try {
            doStreamChat(request, userId, emitter);
        } finally {
            AiTrace.clear();
            UserContext.clear();
        }
    }

    /**
     * 流式主流程：start 事件 → prepareContext →（预置 done / 逐字 delta + 审核 + done）
     *
     * <p>三个失败出口，语义各不相同：
     * <ol>
     *   <li>准备阶段失败：只发 error 事件（用户还什么都没看到）；</li>
     *   <li>生成阶段失败且客户端还在：半截答案落库（msg_status=2）+ error 事件；</li>
     *   <li>客户端断连：只落库不发事件（发了也发不出去），安静收场。</li>
     * </ol>
     *
     * @param request 会话 ID、提问、可选知识库 ID、可选模型 ID
     * @param userId  当前登录用户
     * @param emitter SSE 出口
     */
    private void doStreamChat(ChatRequest request, Long userId, SseEmitter emitter) {
        // 客户端断开标记：onCompletion/onTimeout/onError 任何一个触发都算。
        // 用户中途关页面 = 生成中断，已生成的半截答案照样落库——
        // 用户回来 F5 能看到半截答案，比"提问消失"体验好
        AtomicBoolean clientGone = new AtomicBoolean(false);
        emitter.onCompletion(() -> clientGone.set(true));
        emitter.onTimeout(() -> clientGone.set(true));
        emitter.onError(t -> clientGone.set(true));

        long start = System.currentTimeMillis();
        try {
            sendEvent(emitter, "start", Map.of("message", "已连接，正在检索知识库…"));
        } catch (Exception e) {
            return;
        }

        PreparedContext ctx;
        try {
            ctx = prepareContext(request.getSessionId(), userId, requireQuestion(request),
                    request.getKbId(), request.getModelId());
        } catch (Exception e) {
            log.error("流式问答准备阶段失败：sessionId={}", request.getSessionId(), e);
            sendErrorEvent(emitter, e instanceof BizException ? e.getMessage() : "检索准备失败，请稍后重试");
            completeQuietly(emitter);
            return;
        }

        // 澄清 / 兜底：答案已落库，没有"逐字生成"的过程，done 一次推完。
        // 前端按事件名分发，不需要为这些路径写特殊分支
        if (ctx.presetAnswer() != null) {
            sendDone(emitter, ctx, ctx.presetAnswer(), TokenUsageVO.empty(), null,
                    System.currentTimeMillis() - start, ctx.aiMsg() == null ? null : ctx.aiMsg().getId(),
                    null);
            completeQuietly(emitter);
            return;
        }

        StringBuilder aggregated = new StringBuilder(256);
        try {
            ChatResult result = chatGateway.stream(request.getModelId(), SceneTypeEnum.CHAT,
                    ctx.sessionId(), ctx.prompt(), t -> {
                        aggregated.append(t);
                        // 发送失败（客户端断开）抛异常打断订阅，上游连接不会挂着
                        sendEvent(emitter, "delta", Map.of("t", t));
                    });
            String answer = aggregated.toString();
            if (answer.isBlank()) {
                throw new BizException(500, "模型返回为空");
            }
            // usage 在最后一块的 metadata 里，网关聚合后带回来
            TokenUsageVO usage = toUsage(result.getResponse().getMetadata().getUsage());
            long cost = System.currentTimeMillis() - start;

            // 审核（流式版）：重写走同步调用，done.answer 用最终答案覆盖气泡，用户无感
            AuditResult audit = null;
            if (IntentType.KB_QA.getCode().equals(ctx.intentCode())) {
                try {
                    audit = auditor.auditAndFix(ctx.sessionId(), ctx.question(), answer, ctx.references(),
                            fixMessages -> chatGateway.call(request.getModelId(), SceneTypeEnum.CHAT,
                                    ctx.sessionId(), new Prompt(fixMessages)));
                    answer = audit.getAnswer();
                    if (audit.isFixed()) {
                        log.info("流式审核重写生效：sessionId={}，verdict={}",
                                ctx.sessionId(), audit.getVerdict());
                    }
                } catch (Exception e) {
                    // 审核挂了不能挡住业务：已生成的原答案照常交付，status 按通过处理
                    log.warn("流式审核失败，按原答案交付：sessionId={}，{}", ctx.sessionId(), e.getMessage());
                }
            }

            ChatMessage saved = saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT, answer,
                    result.getModelCode(), usage, toChunkJson(ctx.chunkIds()), cost, MSG_STATUS_SUCCESS,
                    ctx.intentCode(), ctx.rewrittenQuery(), audit);
            updateSession(ctx.session(), ctx.question());

            sendDone(emitter, ctx, answer, usage, result.getModelCode(), cost, saved.getId(), audit);
            completeQuietly(emitter);
            log.info("流式问答完成：sessionId={}，模型={}，tokens={}，耗时 {}ms，intent={}",
                    ctx.sessionId(), result.getModelCode(), usage.getTotalTokens(), cost, ctx.intentCode());
        } catch (Exception e) {
            // 生成/审核阶段失败：半截答案也要落库（msg_status=2），用户回来能看到
            boolean gone = clientGone.get();
            try {
                saveInterrupted(ctx, userId, aggregated.toString(),
                        System.currentTimeMillis() - start);
            } catch (Exception saveError) {
                log.error("半截答案落库失败：sessionId={}", ctx.sessionId(), saveError);
            }
            if (!gone) {
                sendErrorEvent(emitter, e instanceof BizException ? e.getMessage() : "生成中断，请稍后重试");
            }
            completeQuietly(emitter);
            log.warn("流式问答中断：sessionId={}，clientGone={}，已生成 {} 字，原因={}",
                    ctx.sessionId(), gone, aggregated.length(), e.getMessage());
        }
    }

    /**
     * 同步与流式共享的前置步骤：取历史 → 落用户消息 → 意图识别 → 分流 → 改写 → 检索 → 拼 Prompt
     *
     * <p>不是新逻辑，是原同步 chat() 的前置步骤原样搬家。落库收在这里完成
     * （澄清反问、兜底话术、用户提问），调用方不再管落库——
     * 这样两条链路的落库行为不可能不一致。
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @param question  提问原文（调用方已 trim）
     * @param kbId      限定知识库，可空
     * @param modelId   用户指定的模型 ID，可空（只用于提前校验可用性）
     * @return 上下文
     */
    private PreparedContext prepareContext(String sessionId, Long userId, String question,
                                           Long kbId, Long modelId) {
        // 配额拦截放最前面：超限的请求连会话都不用查，
        // 更不该让它跑完检索流水线（向量化是要花钱的）才发现没额度
        quotaService.checkQuota(userId);

        ChatSession session = sessionService.getBySessionId(sessionId, userId);

        // 选了模型就先校验：不在 chat 链里 / 已停用，直接 400。
        // 必须放在检索之前——检索要先花一次向量化调用，等网关里的校验报错时钱已经花了
        if (modelId != null && sceneService.candidates(SceneTypeEnum.CHAT.getCode()).stream()
                .noneMatch(option -> option.getId().equals(modelId))) {
            throw new BizException(400, "所选模型不可用（可能已被停用或移出对话场景），请刷新后重新选择");
        }

        // 历史必须在保存本轮提问之前取，否则本轮问题会出现两次：
        // 一次作为历史，一次作为 Prompt 的【问题】段
        List<ChatMessage> history = chatMessageMapper.listRecent(
                session.getSessionId(), userId, historyRounds * 2);

        // 用户消息先落库：即使后面分类、生成失败，提问也不能丢
        ChatMessage userMessage = new ChatMessage();
        userMessage.setSessionId(session.getSessionId());
        userMessage.setUserId(userId);
        userMessage.setMsgRole(ROLE_USER);
        userMessage.setContent(question);
        userMessage.setMsgStatus(MSG_STATUS_SUCCESS);
        // 用户提问不经过 L1/L2 审核，audit_status 显式写"通过"，
        // 避免 MyBatis 传 null 覆盖表默认值触发 NOT NULL 约束
        userMessage.setAuditStatus(AUDIT_STATUS_PASS);
        chatMessageMapper.saveMessage(userMessage);

        // 意图识别（规则 → 模型 → 兜底 kb_qa）；分类完回写，用户消息的意图列不缺
        IntentResult intent = intentClassifier.classify(question, history, session.getSessionId());
        IntentType type = intent.type() == null ? IntentType.KB_QA : intent.type();
        patchIntent(userMessage.getId(), type.getCode(), null);

        log.info("意图分流：sessionId={}，intent={}", session.getSessionId(), type.getCode());

        // 澄清：不检索、不生成，反问一句整块返回。
        // 落库在这里做完（含 aiMsg 带回），调用方只组装 VO / 推事件，不再管落库。
        // 反问也是一条正常回答：msg_status 用成功——澄清不是失败，是一次回答，只是内容是个问句
        if (type == IntentType.CLARIFY) {
            String clarifyText = intent.getClarifyQuestion();
            ChatMessage aiMsg = saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT,
                    clarifyText, null, null, "[]", 0L, MSG_STATUS_SUCCESS,
                    IntentType.CLARIFY.getCode(), null);
            updateSession(session, question);
            log.info("问答澄清：sessionId={}，反问={}", session.getSessionId(), clarifyText);
            return new PreparedContext(session.getSessionId(), session, question, type.getCode(),
                    null, List.of(), List.of(), null, clarifyText, aiMsg,
                    intent.getClarifyOptions() == null ? List.of() : intent.getClarifyOptions(), null);
        }

        // 闲聊 / 超范围：不检索，直接答。Prompt 组装与原 chatWithoutRetrieval 同源
        if (type != IntentType.KB_QA) {
            List<Message> messages = new ArrayList<>();
            messages.add(new SystemMessage(promptBuilder.chatSystem(type)));
            // 闲聊不需要长记忆，最近两轮足够；带多了纯烧 token
            int from = Math.max(0, history.size() - 4);
            for (ChatMessage message : history.subList(from, history.size())) {
                if (ROLE_USER.equals(message.getMsgRole())) {
                    messages.add(new UserMessage(message.getContent()));
                } else {
                    messages.add(new AssistantMessage(message.getContent()));
                }
            }
            messages.add(new UserMessage(question));
            return new PreparedContext(session.getSessionId(), session, question, type.getCode(),
                    new Prompt(messages), List.of(), List.of(), null, null, null, null, null);
        }

        // 指代改写（只对知识库问答，且有多轮时才会真的调模型）：
        // 改写生效就回写，前端和历史都能看到"我理解的问题是……"
        String searchQuery = queryRewriter.rewrite(question, history, session.getSessionId());
        // 规范化一次：没改写就记 null。落库、ctx、前端展示用的都是这一份
        String rewrittenForDb = searchQuery.equals(question) ? null : searchQuery;
        if (rewrittenForDb != null) {
            patchIntent(userMessage.getId(), type.getCode(), rewrittenForDb);
        }

        // 检索（用改写后的问题，原句传给三级降级用；生成仍用原句）。
        // embedding 接口超时/欠费也会抛异常，这里必须自己兜住：
        // 不兜的话用户消息已落库、接口却 500，用户只看到"系统繁忙"
        RetrievalResult retrieval;
        try {
            retrieval = retrievalService.listRelevantChunkWithTrace(searchQuery, question, kbId);
        } catch (Exception e) {
            log.error("检索失败，降级为无上下文回答：sessionId={}", session.getSessionId(), e);
            ChatMessage aiMsg = saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT,
                    RETRIEVAL_ERROR_ANSWER, null, null, "[]", 0L, MSG_STATUS_SUCCESS,
                    type.getCode(), rewrittenForDb);
            updateSession(session, question);
            return new PreparedContext(session.getSessionId(), session, question, type.getCode(),
                    null, List.of(), List.of(), rewrittenForDb, RETRIEVAL_ERROR_ANSWER, aiMsg,
                    null, null);
        }

        // 检索为空：不调模型，直接兜底。
        // 把空上下文交给模型，它一定会编——这是幻觉最主要的来源
        List<RetrievalChunkVO> chunks = retrieval.getRefs();
        if (chunks.isEmpty()) {
            ChatMessage aiMsg = saveMessage(session.getSessionId(), userId, ROLE_ASSISTANT,
                    NO_CONTEXT_ANSWER, null, null, "[]", 0L, MSG_STATUS_SUCCESS,
                    type.getCode(), rewrittenForDb);
            updateSession(session, question);
            log.info("问答兜底：sessionId={}，原因=无命中", session.getSessionId());
            return new PreparedContext(session.getSessionId(), session, question, type.getCode(),
                    null, List.of(), List.of(), rewrittenForDb, NO_CONTEXT_ANSWER, aiMsg, null,
                    retrieval.getTrace());
        }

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

        // 生成用原句：模型手里已经有完整历史，它自己知道"它"指什么
        Prompt prompt = promptBuilder.build(question, chunks, history);
        return new PreparedContext(session.getSessionId(), session, question, type.getCode(),
                prompt, references, chunkIds, rewrittenForDb, null, null, null, retrieval.getTrace());
    }

    /**
     * 生成中断后的落库：有半截答案落 msg_status=2（中断），一个字没有才落失败
     *
     * @param ctx     上下文；为 null 说明还没走到生成，无事可做
     * @param userId  当前登录用户
     * @param partial 已生成的半截答案；可能为空串
     * @param cost    到中断为止的耗时（毫秒）
     */
    private void saveInterrupted(PreparedContext ctx, Long userId, String partial, long cost) {
        if (ctx == null || ctx.presetAnswer() != null) {
            return;
        }
        if (partial == null || partial.isBlank()) {
            saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT, "本次回答生成失败：生成中断",
                    null, null, null, cost, MSG_STATUS_FAILED, ctx.intentCode(), ctx.rewrittenQuery());
            return;
        }
        // 半截答案落库：msg_status=2 生成中断，用户回来 F5 能看到已生成的部分
        saveMessage(ctx.sessionId(), userId, ROLE_ASSISTANT, partial,
                null, null, toChunkJson(ctx.chunkIds()), cost, MSG_STATUS_INTERRUPTED,
                ctx.intentCode(), ctx.rewrittenQuery());
        updateSession(ctx.session(), ctx.question());
    }

    /**
     * 发送一个 SSE 事件（数据序列化成 JSON）
     *
     * @param emitter SSE 出口
     * @param event   事件名：start / delta / done / error
     * @param data    载荷，序列化为 JSON
     */
    private void sendEvent(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(toJson(data), MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            // 发送失败几乎都是客户端断开：转成运行时异常向上抛，
            // 让 gateway 的订阅链被打断，连接不会挂着空耗线程
            throw new IllegalStateException("SSE 发送失败（客户端可能已断开）", e);
        }
    }

    /**
     * 发送完成事件：完整答案 + 引用 + 用量 + 审核 + 检索 trace
     *
     * <p>done.answer 是<b>最终答案</b>（审核重写过就是新答案），前端用它整体覆盖气泡，
     * 防止逐块推送丢块。澄清/兜底路径 usage 三项全 0、引用为空——字段齐全，
     * 前端不用为这些路径写特殊分支。
     *
     * @param emitter   SSE 出口
     * @param ctx       上下文
     * @param answer    最终答案
     * @param usage     token 用量
     * @param modelCode 实际答话的模型；预置路径为 null
     * @param cost      端到端耗时（毫秒）
     * @param messageId 落库后的消息 ID（反馈用）
     * @param audit     审核结果；未审核传 null（按通过处理）
     */
    private void sendDone(SseEmitter emitter, PreparedContext ctx, String answer, TokenUsageVO usage,
                          String modelCode, Long cost, Long messageId, AuditResult audit) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("messageId", messageId);
        data.put("answer", answer);
        data.put("intent", ctx.intentCode());
        data.put("references", ctx.references() == null ? List.of() : ctx.references());
        data.put("rewrittenQuery", ctx.rewrittenQuery());
        data.put("modelCode", modelCode);
        data.put("costMillis", cost);
        data.put("usage", usage);
        data.put("auditStatus", audit == null ? AUDIT_STATUS_PASS : toAuditStatus(audit.getVerdict()));
        data.put("auditReason", audit == null ? null : audit.getProblem());
        data.put("retrieval", ctx.trace());
        data.put("clarifyOptions", ctx.clarifyOptions() == null ? List.of() : ctx.clarifyOptions());
        sendEvent(emitter, "done", data);
    }

    /**
     * 发送失败事件
     *
     * @param emitter SSE 出口
     * @param message 人话错误描述
     */
    private void sendErrorEvent(SseEmitter emitter, String message) {
        try {
            sendEvent(emitter, "error", Map.of("message", message == null ? "生成失败" : message));
        } catch (Exception ignore) {
            // 客户端已断开，事件发不出去就算了——落库在调用方已经完成
        }
    }

    /**
     * 完成 emitter。断连后再 complete 会抛 IllegalStateException，吞掉即可——
     * 容器的连接清理自己做，我们不该也不需要再管
     *
     * @param emitter SSE 出口
     */
    private void completeQuietly(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (Exception ignore) {
            // 客户端已断开时的 complete 异常没有处理价值
        }
    }

    /**
     * 当前登录用户，网关没透传就 401
     *
     * @return 用户 ID
     */
    private Long requireUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            // 要么 Token 过期，要么绕过了网关直连 8083
            throw new BizException(401, "未登录或登录已过期");
        }
        return userId;
    }

    /**
     * 提问非空校验
     *
     * @param request 问答请求
     * @return trim 后的提问
     */
    private String requireQuestion(ChatRequest request) {
        if (request.getQuestion() == null || request.getQuestion().isBlank()) {
            throw new BizException(400, "提问内容不能为空");
        }
        return request.getQuestion().trim();
    }

    /**
     * 会话 ID 非空校验
     *
     * @param request 问答请求
     */
    private void requireSessionId(ChatRequest request) {
        if (request.getSessionId() == null || request.getSessionId().isBlank()) {
            throw new BizException(400, "会话 id 不能为空");
        }
    }

    /**
     * 组装回答 VO 的统一出口
     *
     * @param answer         回答正文
     * @param references     引用列表
     * @param usage          token 用量
     * @param cost           端到端耗时（毫秒）
     * @param modelCode      实际模型名；未调用模型传 null
     * @param intent         意图编码
     * @param rewrittenQuery 改写后的问题；未改写传 null
     * @return 回答 VO
     */
    private ChatAnswerVO buildAnswer(String answer, List<ReferenceVO> references, TokenUsageVO usage,
                                     long cost, String modelCode, String intent, String rewrittenQuery) {
        ChatAnswerVO answerVO = new ChatAnswerVO();
        answerVO.setAnswer(answer);
        answerVO.setReferences(references);
        answerVO.setModelCode(modelCode);
        answerVO.setUsage(usage);
        answerVO.setCostMillis(cost);
        answerVO.setIntent(intent);
        answerVO.setRewrittenQuery(rewrittenQuery);
        return answerVO;
    }

    /**
     * 回写用户消息的意图与改写结果
     *
     * @param messageId      用户消息主键
     * @param intent         意图编码
     * @param rewrittenQuery 改写后的问题；未改写传 null
     */
    private void patchIntent(Long messageId, String intent, String rewrittenQuery) {
        ChatMessage patch = new ChatMessage();
        patch.setId(messageId);
        patch.setIntent(intent);
        patch.setRewrittenQuery(rewrittenQuery);
        chatMessageMapper.updateIntent(patch);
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
     * 落一条消息（不带审核信息，走 12 参重载并视为"审核通过"）
     *
     * <p>澄清、闲聊、兜底、失败消息都走本方法：这些路径没有"资料可对照"的答案，
     * 审核无意义，auditStatus 直接写 1（通过），前端不需要为它们渲染任何审核元素。
     *
     * @param sessionId      会话业务 ID
     * @param userId         当前用户
     * @param role           user / assistant
     * @param content        正文
     * @param modelCode      实际调用的模型名；用户消息、兜底消息、失败消息传 null
     * @param usage          token 用量；无模型调用时传 null
     * @param chunkJson      命中块 ID 的 JSON；无引用传 "[]"（前端 JSON.parse 不炸）
     * @param costTime       耗时（毫秒）；用户消息传 null
     * @param msgStatus      0 成功 1 失败；用户消息传 null（库里有默认值 0）
     * @param intent         意图编码；用户消息在分类前落库传 null（分类后由 patchIntent 回写）
     * @param rewrittenQuery 改写后用于检索的问题；未改写传 null
     * @return 落库后的消息实体（主键已回填）
     */
    private ChatMessage saveMessage(String sessionId, Long userId, String role, String content,
                                    String modelCode, TokenUsageVO usage, String chunkJson,
                                    Long costTime, Integer msgStatus, String intent, String rewrittenQuery) {
        return saveMessage(sessionId, userId, role, content, modelCode, usage, chunkJson,
                costTime, msgStatus, intent, rewrittenQuery, null);
    }

    /**
     * 落一条消息（带审核结果）
     *
     * @param auditResult 审核结果；不走审核的路径传 null（落库按"通过"处理）
     * @return 落库后的消息实体（主键已回填）
     */
    private ChatMessage saveMessage(String sessionId, Long userId, String role, String content,
                                    String modelCode, TokenUsageVO usage, String chunkJson,
                                    Long costTime, Integer msgStatus, String intent, String rewrittenQuery,
                                    AuditResult auditResult) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId);
        message.setUserId(userId);
        message.setMsgRole(role);
        message.setContent(content);
        message.setRetrievedChunks(chunkJson);
        message.setCostTime(costTime);
        message.setMsgStatus(msgStatus == null ? MSG_STATUS_SUCCESS : msgStatus);
        message.setIntent(intent);
        message.setRewrittenQuery(rewrittenQuery);
        if (auditResult == null) {
            message.setAuditStatus(AUDIT_STATUS_PASS);
        } else {
            message.setAuditStatus(toAuditStatus(auditResult.getVerdict()));
            message.setAuditReason(auditResult.getProblem());
        }
        if (usage != null) {
            message.setModelCode(modelCode);
            message.setPromptTokens(usage.getPromptTokens());
            message.setCompletionTokens(usage.getCompletionTokens());
            message.setTotalTokens(usage.getTotalTokens());
        }
        chatMessageMapper.saveMessage(message);
        // saveMessage 配了 useGeneratedKeys，插入后主键已回填——
        // 返回实体让主流程把消息 ID 带给前端（反馈要用）
        return message;
    }

    /**
     * 审核判定 → 落库状态
     *
     * <p>映射关系：partially=2（部分超出）、hallucination=3（未通过已放行带标记）、
     * 其余（含 null）=1 通过。"未审 0"只留给历史脏数据，新代码不产生。
     *
     * @param verdict 判定：grounded / partially / hallucination
     * @return audit_status 落库值
     */
    private int toAuditStatus(String verdict) {
        if ("partially".equals(verdict)) {
            return AUDIT_STATUS_PARTIAL;
        }
        if ("hallucination".equals(verdict)) {
            return AUDIT_STATUS_FAILED;
        }
        return AUDIT_STATUS_PASS;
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
        if (chunkIds == null) {
            return "[]";
        }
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

    /**
     * SSE 载荷序列化
     *
     * @param data 载荷对象
     * @return JSON 字符串
     */
    private String toJson(Object data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("SSE 数据序列化失败", e);
        }
    }
}
