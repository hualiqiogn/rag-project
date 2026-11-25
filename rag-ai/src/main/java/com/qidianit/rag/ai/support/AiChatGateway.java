package com.qidianit.rag.ai.support;

import com.qidianit.rag.ai.dto.AiCallLogDTO;
import com.qidianit.rag.ai.dto.ChatResult;
import com.qidianit.rag.ai.entity.AiModel;
import com.qidianit.rag.ai.enums.AiCallSceneEnum;
import com.qidianit.rag.ai.enums.AiCallStatusEnum;
import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.interceptor.UserContext;
import com.qidianit.rag.ai.service.AiCallLogService;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 对话模型统一出口：负责降级 + 记账，业务代码只需要说"我要 chat"。
 *
 * <p><b>为什么要收这一层</b>：降级重试和 token 记账都是横切逻辑，
 * 写在业务里会变成"每个调用点都要记得抄一遍"，抄漏一个就少一笔账。
 * 收口到这里之后，业务侧只剩一行 {@code chatGateway.call(...)}。
 *
 * <p><b>降级规则</b>：按 sort 顺序逐个试，成功即返回；全失败才抛异常。
 * 失败也记账——失败的调用可能已经扣了 token，不记的话成本会漏一块，
 * 而且"哪个模型老失败"这个问题只有靠失败日志才能回答。
 *
 * <p><b>embedding 不走这里</b>：向量模型换一个，向量空间就变了，
 * 已入库的向量全部失真，所以它必须快速失败，不能降级。见 {@code RetrievalServiceImpl}。
 *
 * @author 戴着假发的程序员
 */
@Component
public class AiChatGateway {

    private static final Logger log = LoggerFactory.getLogger(AiChatGateway.class);

    private final AiModelRouter modelRouter;

    private final ModelFactory modelFactory;

    private final AiCallLogService callLogService;

    /**
     * 单次流式生成的总超时：blockLast 的看门狗。
     * 没有它，模型半死不活地挂着时用户连接就一直占着线程池
     */
    @Value("${rag.chat.stream-timeout-millis:120000}")
    private long streamTimeoutMillis;

    public AiChatGateway(AiModelRouter modelRouter,
                         ModelFactory modelFactory,
                         AiCallLogService callLogService) {
        this.modelRouter = modelRouter;
        this.modelFactory = modelFactory;
        this.callLogService = callLogService;
    }

    /**
     * 按场景调用（用户没有指定模型）
     *
     * @param scene     场景
     * @param sessionId 会话业务 ID（记账用，可为 null）
     * @param prompt    完整 Prompt（系统提示 + 历史 + 本轮问题）
     * @return 带实际模型名的调用结果
     */
    public ChatResult call(SceneTypeEnum scene, String sessionId, Prompt prompt) {
        return call(scene, sessionId, prompt, modelRouter.candidates(scene));
    }

    /**
     * 按场景调用，并优先使用用户指定的模型
     *
     * <p>用户选的模型排在第一位，但它后面的降级链仍然保留——
     * 指定了模型不等于"只准用它"，它挂了还是应该用备用的顶上。
     *
     * @param modelId   用户指定的模型 ID，可空
     * @param scene     场景
     * @param sessionId 会话业务 ID
     * @param prompt    完整 Prompt
     * @return 带实际模型名的调用结果
     */
    public ChatResult call(Long modelId, SceneTypeEnum scene, String sessionId, Prompt prompt) {
        List<AiModel> candidates = buildCandidates(modelId, scene);
        return call(scene, sessionId, prompt, candidates);
    }

    /**
     * 流式调用：逐块把增量文本推给 deltaConsumer，全部块到齐后返回聚合结果
     *
     * <p><b>流式下降级规则与同步版不同</b>：同步版失败就换下一个；
     * 流式必须先问"失败发生在第几个块"——
     * <ul>
     *   <li>首块之前失败：用户什么都没看到，换下一个模型，体验无缝；</li>
     *   <li>首块之后失败：<b>认输</b>。换模型重试的答案是"另一篇开头"，
     *       拼在已推给用户的内容后面就是精神分裂。把异常抛给上层，
     *       由上层把已生成的半截答案落库（msg_status=2）并给前端发中断事件。</li>
     * </ul>
     *
     * <p><b>Flux.defer 不是耍帅</b>：不包 defer，stream() 一被调用就立刻建立连接、
     * 打日志，"换下一个模型"的分支根本来不及生效。defer 让整条候选链推迟到
     * 真正被订阅（blockLast）时才构建。
     *
     * <p><b>记账</b>：流式的 usage 只在最后一块的 metadata 里（DashScope 行为），
     * 逐块覆盖 AtomicReference，blockLast 返回后拿到的就是总量——成败都记。
     *
     * @param modelId       用户指定的模型 ID，可空
     * @param scene         场景
     * @param sessionId     会话业务 ID
     * @param prompt        完整 Prompt
     * @param deltaConsumer 每个增量文本块的出口（往 SseEmitter 发 delta 事件）；
     *                      消费者抛异常（客户端断开）会打断订阅，上游连接不会挂着
     * @return 聚合结果：response 是最后一块（usage 在其 metadata 里），modelCode 是实际答话的模型
     */
    public ChatResult stream(Long modelId, SceneTypeEnum scene, String sessionId, Prompt prompt,
                             Consumer<String> deltaConsumer) {
        List<AiModel> candidates = buildCandidates(modelId, scene);
        Exception last = null;
        for (AiModel model : candidates) {
            long start = System.currentTimeMillis();
            StringBuilder aggregated = new StringBuilder(256);
            AtomicReference<ChatResponse> lastResponse = new AtomicReference<>();
            AtomicBoolean firstDeltaSent = new AtomicBoolean(false);
            try {
                Flux<ChatResponse> flux = Flux.defer(() -> modelFactory.chatModel(model).stream(prompt));
                flux.doOnNext(response -> {
                    String text = response.getResult() == null ? null
                            : response.getResult().getOutput().getText();
                    if (text != null && !text.isEmpty()) {
                        // 消费者抛异常 = 客户端断开，异常会向上传播取消订阅，不会卡死连接
                        deltaConsumer.accept(text);
                        aggregated.append(text);
                        firstDeltaSent.set(true);
                    }
                    lastResponse.set(response);
                }).blockLast(Duration.ofMillis(streamTimeoutMillis));

                long cost = System.currentTimeMillis() - start;
                record(scene, sessionId, model.getModelCode(), lastResponse.get(), null, cost);
                return new ChatResult(model.getId(), lastResponse.get(), model.getModelCode(), cost);
            } catch (Exception e) {
                long cost = System.currentTimeMillis() - start;
                if (firstDeltaSent.get()) {
                    // 首块之后失败：认输。失败也记账——可能已经扣了 token
                    record(scene, sessionId, model.getModelCode(), null,
                            "流式生成中断（已输出 " + aggregated.length() + " 字）：" + e.getMessage(), cost);
                    throw new BizException(500, "生成中断：模型 " + model.getModelCode()
                            + " 输出 " + aggregated.length() + " 字后失败");
                }
                // 首块之前失败：还能换下一个
                record(scene, sessionId, model.getModelCode(), null, e.getMessage(), cost);
                last = e;
                log.warn("模型 {} 流式调用失败（{}ms），尝试下一个：{}",
                        model.getModelCode(), cost, e.getMessage());
            }
        }
        throw new BizException(500, "所有模型均不可用："
                + (last == null || last.getMessage() == null ? "无可用模型" : last.getMessage()));
    }

    /**
     * 组装候选链：用户指定的模型插队到首位（去重），其后保持场景配置的降级顺序
     *
     * @param modelId 用户指定的模型 ID，可空
     * @param scene   场景
     * @return 候选模型（已按优先级排好）
     */
    private List<AiModel> buildCandidates(Long modelId, SceneTypeEnum scene) {
        List<AiModel> candidates = new ArrayList<>(modelRouter.candidates(scene));
        if (modelId == null) {
            return candidates;
        }
        AiModel picked = candidates.stream()
                .filter(model -> model.getId().equals(modelId))
                .findFirst()
                .orElseThrow(() -> new BizException(400,
                        "所选模型不在「" + scene.getLabel() + "」的可用列表中，可能未配置 API Key 或已停用"));
        // 先移除再插到首位：add(0, picked) 不去重的话，这个模型会在链上出现两次，
        // 它自己失败一次之后还要再被重试一次，白白多等一个超时
        candidates.removeIf(model -> model.getId().equals(modelId));
        candidates.add(0, picked);
        return candidates;
    }

    /**
     * 按给定顺序逐个尝试，直到有一个成功
     *
     * @param scene     场景
     * @param sessionId 会话业务 ID
     * @param prompt    Prompt
     * @param models    候选模型（已按优先级排好）
     * @return 调用结果
     */
    private ChatResult call(SceneTypeEnum scene, String sessionId, Prompt prompt, List<AiModel> models) {
        Exception last = null;
        for (AiModel model : models) {
            long start = System.currentTimeMillis();
            try {
                ChatResponse response = modelFactory.chatModel(model).call(prompt);
                long cost = System.currentTimeMillis() - start;
                record(scene, sessionId, model.getModelCode(), response, null, cost);
                return new ChatResult(model.getId(), response, model.getModelCode(), cost);
            } catch (Exception e) {
                long cost = System.currentTimeMillis() - start;
                last = e;
                record(scene, sessionId, model.getModelCode(), null, e.getMessage(), cost);
                log.warn("模型 {} 调用失败（{}ms），尝试下一个：{}",
                        model.getModelCode(), cost, e.getMessage());
            }
        }
        throw new BizException(500, "所有模型均不可用："
                + (last == null || last.getMessage() == null ? "无可用模型" : last.getMessage()));
    }

    /**
     * 记一次调用（成功失败都记）
     *
     * @param scene     场景
     * @param sessionId 会话业务 ID
     * @param modelCode 实际调用的模型名
     * @param response  模型响应；失败时传 null
     * @param errorMsg  失败原因；成功时传 null
     * @param costTime  耗时（毫秒）
     */
    private void record(SceneTypeEnum scene, String sessionId, String modelCode,
                        ChatResponse response, String errorMsg, long costTime) {
        Usage usage = response == null || response.getMetadata() == null
                ? null : response.getMetadata().getUsage();
        int promptTokens = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int completionTokens = usage == null || usage.getCompletionTokens() == null
                ? 0 : usage.getCompletionTokens();
        int totalTokens = usage == null || usage.getTotalTokens() == null
                ? promptTokens + completionTokens : usage.getTotalTokens();

        AiCallLogDTO callLog = new AiCallLogDTO();
        callLog.setSessionId(sessionId);
        callLog.setUserId(UserContext.getUserId());
        callLog.setScene(AiCallSceneEnum.valueOf(scene.name()));
        callLog.setModelCode(modelCode);
        callLog.setPromptTokens(promptTokens);
        callLog.setCompletionTokens(completionTokens);
        callLog.setTotalTokens(totalTokens);
        callLog.setCostTime(costTime);
        callLog.setStatus(errorMsg == null ? AiCallStatusEnum.SUCCESS : AiCallStatusEnum.FAILED);
        callLog.setErrorMsg(errorMsg);
        callLogService.record(callLog);
    }
}
