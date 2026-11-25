package com.qidianit.rag.ai.mapper;

import com.qidianit.rag.ai.entity.ChatMessage;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 消息 Mapper（chat_message，MySQL 主库）
 *
 * <p>只有一个查询方法 {@link #listRecent}，历史和拼 Prompt 都用它——
 * 两者要的都是"最近 N 条、按时间正序"，区别只在 N（历史取 200，拼 Prompt 取轮数×2）。
 * 硬拆成两个方法只会多一份几乎一样的 SQL。
 *
 * <p>返回实体而不是 VO：历史展示要把 {@code retrieved_chunks} 的块 ID 回 PG 补齐成
 * 引用卡片，这个转换只有在拿到实体里的 JSON 字符串后才做得了。
 *
 * @author 戴着假发的程序员
 */
public interface ChatMessageMapper {

    /**
     * 保存一条消息
     *
     * @param message 消息实体，插入后回填自增主键
     * @return 影响行数
     */
    int saveMessage(ChatMessage message);

    /**
     * 取最近 N 条消息（用于拼多轮历史），返回时按时间正序
     *
     * <p>先倒序取 N 条再翻转，是为了拿到"最近"的 N 条；
     * 直接正序 limit N 拿到的是最早的 N 条，对话一长就永远只记得开头。
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @param limit     最多条数（一轮问答 2 条，所以通常是 轮数×2）
     * @return 消息列表，按 id 正序；无数据时为空列表
     */
    List<ChatMessage> listRecent(@Param("sessionId") String sessionId,
                                 @Param("userId") Long userId,
                                 @Param("limit") int limit);

}
