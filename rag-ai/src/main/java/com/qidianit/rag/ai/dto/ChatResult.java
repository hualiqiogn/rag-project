package com.qidianit.rag.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * 一次对话模型的调用结果
 *
 * <p><b>为什么要把 modelCode 带回来</b>：降级链上真正答话的可能不是第一个模型。
 * 如果调用方还按"配置里的模型名"写 chat_message.model_code，
 * 数据库里记的模型和实际用的模型就对不上——统计"哪个模型答得多、答得好"时，
 * 数据是错的，而且错得看不出来。
 *
 * @author 戴着假发的程序员
 */
@Data
@AllArgsConstructor
public class ChatResult {

    /** 用户指定的模型 ID；没指定时为 null */
    private Long modelId;

    /** 模型原始响应（正文、usage、finishReason 都在里面） */
    private ChatResponse response;

    /** 实际答话的模型名，写 chat_message 用 */
    private String modelCode;

    /** 本次调用耗时（毫秒），只含模型往返，不含检索与落库 */
    private long costTime;
}
