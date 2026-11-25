package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.dto.ChatRequest;
import com.qidianit.rag.ai.vo.ChatAnswerVO;

/**
 * 问答服务（RAG 的 "AG"：检索到的资料 + 大模型生成）
 *
 * @author 戴着假发的程序员
 */
public interface ChatService {

    /**
     * 一次完整问答：检索 → 拼 Prompt → 生成 → 落库 → 返回
     *
     * @param request 会话 ID、提问、可选知识库 ID
     * @return 回答正文、引用列表、token 用量、耗时
     */
    ChatAnswerVO chat(ChatRequest request);
}
