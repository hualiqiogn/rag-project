package com.qidianit.rag.ai.support;

import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.enums.IntentType;
import com.qidianit.rag.ai.vo.ReferenceVO;
import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Prompt 组装器
 *
 * <p>RAG 的效果有一半取决于这段文字怎么写。三条硬约束：
 * <ol>
 *   <li><b>编号必须和引用列表一一对应</b>：资料按 1..N 编号，正文里写 [1]，
 *       前端就能把 [1] 渲染成可点的卡片。<b>送给模型的块被截断后编号要重排</b>，
 *       否则会出现"正文标了 [5]，但模型只见过 3 块"的错位；</li>
 *   <li><b>明确允许说"不知道"</b>：不写这句，模型遇到无关资料会硬凑答案，
 *       这比答不上来更伤可信度；</li>
 *   <li><b>历史只带最近几轮</b>：多轮能解决"它叫什么"这类指代，
 *       但全量历史会把 Token 吃光，反而挤掉参考资料。</li>
 * </ol>
 *
 * @author 戴着假发的程序员
 */
@Component
public class PromptBuilder {

    /** 系统提示：角色、边界、引用规则，一次写清 */
    private static final String SYSTEM_PROMPT = """
            你是一个企业知识库问答助手。请严格遵守以下规则：
            1. 只依据【参考资料】中的内容回答，不要使用资料以外的知识；
            2. 如果参考资料不足以回答，请直接说明"知识库中没有找到相关内容"，不要编造；
            3. 引用参考资料时，在相应句子末尾标注编号，如 [1] 或 [1][2]，编号必须与参考资料一致；
            4. 用中文回答，可以用 Markdown 排版（列表、加粗、代码块），但不要整段复制资料原文。
            """;

    /** 没有检索到资料时的占位文案：让模型知道"这次真的没有"，而不是"忘了给我资料" */
    private static final String EMPTY_CONTEXT = "（本次没有从知识库中检索到相关资料）";

    /** 闲聊场景的 system：不引用资料、回答简短口语化 */
    private static final String CHAT_SYSTEM = """
            你是 RAG 智能知识库助手。现在是普通对话，不需要引用任何资料。
            要求：回答简洁口语化，不超过三句话；不确定的事不要编。
            用户问"你能做什么"时，告诉他：可以就知识库里的文档提问，也可以闲聊；上传文档后能问得更准。
            """;

    /** 超出范围场景的 system：一句话说明边界，再给一条可行建议 */
    private static final String OOS_SYSTEM = """
            你是 RAG 智能知识库助手。用户这个问题超出了知识库的范围（不是已上传文档里的内容）。
            要求：用一句话说明你只负责知识库里的内容，再给一条可行建议（换个问法、上传相关文档）。
            不要编造事实，不要长篇大论。
            """;

    /**
     * 不走检索时的 system prompt（闲聊 / 超范围共用）
     *
     * <p>{@code chatSystem(null)} 会返回 CHAT_SYSTEM——null != OUT_OF_SCOPE 成立。
     * 这是故意的兜底：意图字段万一缺失，按"闲聊"降级比按"超范围"降级更温和。
     *
     * @param intent 意图类型，只区分 OUT_OF_SCOPE 与其他
     * @return 对应场景的 system 提示词
     */
    public String chatSystem(IntentType intent) {
        return intent == IntentType.OUT_OF_SCOPE ? OOS_SYSTEM : CHAT_SYSTEM;
    }

    /**
     * 组装一次问答的 Prompt
     *
     * @param question 用户问句
     * @param chunks   命中的知识块，顺序即引用编号顺序；允许为空
     * @param history  最近几轮历史消息，按时间正序；允许为空
     * @return 可直接喂给 ChatModel 的 Prompt
     */
    public Prompt build(String question, List<RetrievalChunkVO> chunks, List<ChatMessage> history) {
        List<Message> messages = new ArrayList<>(2 + (history == null ? 0 : history.size()));
        messages.add(new SystemMessage(SYSTEM_PROMPT));
        if (history != null) {
            appendHistory(messages, history);
        }
        messages.add(new UserMessage(buildUserContent(question, chunks)));
        return new Prompt(messages);
    }

    /**
     * 知识问答的 system 提示词
     *
     * <p>审核重写（{@link AnswerAuditor}）要复用同一份约束：
     * 重写出的答案必须和初答受同样的规则管，否则重写反而绕过了规矩。
     *
     * @return system 提示词原文
     */
    public String system() {
        return SYSTEM_PROMPT;
    }

    /**
     * 把引用列表拼成"【参考资料】"段
     *
     * <p>审核裁判和重写 Prompt 都直接吃 ReferenceVO（它们手里没有 RetrievalChunkVO），
     * 编号规则与 {@link #build} 完全一致：第 i 项就是正文里的 [i+1]。
     *
     * @param refs 引用列表，允许为空
     * @return 带编号的资料段；空列表给占位文案
     */
    public String buildContext(List<ReferenceVO> refs) {
        StringBuilder builder = new StringBuilder(1024);
        builder.append("【参考资料】\n");
        if (refs == null || refs.isEmpty()) {
            builder.append(EMPTY_CONTEXT).append('\n');
            return builder.toString();
        }
        for (int i = 0; i < refs.size(); i++) {
            ReferenceVO reference = refs.get(i);
            builder.append('[').append(i + 1).append("] 文档 ")
                    .append(reference.getDocId()).append(" · 第 ")
                    .append(reference.getChunkIndex()).append(" 块\n")
                    .append(reference.getContent() == null ? "" : reference.getContent().trim())
                    .append("\n\n");
        }
        return builder.toString();
    }

    /**
     * 把历史消息转成模型能认的 user / assistant 消息
     *
     * <p>失败的助手消息跳过：把"生成失败"当成助手说过的话喂回去，
     * 模型会顺着这个语气继续道歉，答非所问。
     *
     * @param messages 消息容器，按顺序追加
     * @param history  历史消息
     */
    private void appendHistory(List<Message> messages, List<ChatMessage> history) {
        for (ChatMessage message : history) {
            if (message.getContent() == null || message.getContent().isBlank()) {
                continue;
            }
            if (message.getMsgStatus() != null && message.getMsgStatus() != 0) {
                continue;
            }
            if ("user".equals(message.getMsgRole())) {
                messages.add(new UserMessage(message.getContent()));
            } else if ("assistant".equals(message.getMsgRole())) {
                messages.add(new AssistantMessage(message.getContent()));
            }
        }
    }

    /**
     * 拼"参考资料 + 问题"这一段
     *
     * <p>资料在前、问题在后：模型对靠近结尾的指令更敏感，问题放最后能减少
     * "答到资料里去了"的情况。
     *
     * @param question 用户问句
     * @param chunks   命中的知识块
     * @return 用户消息正文
     */
    private String buildUserContent(String question, List<RetrievalChunkVO> chunks) {
        StringBuilder builder = new StringBuilder(1024);
        builder.append("【参考资料】\n");
        if (chunks == null || chunks.isEmpty()) {
            builder.append(EMPTY_CONTEXT).append('\n');
        } else {
            for (int i = 0; i < chunks.size(); i++) {
                RetrievalChunkVO chunk = chunks.get(i);
                // 编号从 1 开始，与前端引用卡片的 [1][2] 严格对应
                builder.append('[').append(i + 1).append("] 文档 ")
                        .append(chunk.getDocId()).append(" · 第 ")
                        .append(chunk.getChunkIndex()).append(" 块\n")
                        .append(chunk.getContent() == null ? "" : chunk.getContent().trim())
                        .append("\n\n");
            }
        }
        builder.append("【问题】\n").append(question);
        return builder.toString();
    }
}
