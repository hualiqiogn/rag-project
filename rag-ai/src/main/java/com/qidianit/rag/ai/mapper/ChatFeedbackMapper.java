package com.qidianit.rag.ai.mapper;

import com.qidianit.rag.ai.entity.ChatFeedback;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 消息反馈 Mapper（chat_feedback，MySQL 主库）
 *
 * <p>没有按 id 查单条的方法：反馈的入口只有"我对某条消息表态"，
 * 归属校验靠 chat_message 三重校验，本表自己的查询只需要
 * "这个人在这条消息上的反馈"（upsert 前置检查）和"这个人对一批消息的反馈"（历史回显）。
 *
 * @author 戴着假发的程序员
 */
public interface ChatFeedbackMapper {

    /**
     * 取某人对某条消息的反馈（一人一条，uk_msg_user 保证最多一条）
     *
     * @param messageId 消息 ID
     * @param userId    反馈人 ID
     * @return 反馈实体；没反馈过返回 null
     */
    ChatFeedback getByMessageAndUser(@Param("messageId") Long messageId,
                                     @Param("userId") Long userId);

    /**
     * 取某人对一批消息的反馈（历史回显批量用，一次 in 查询而不是逐条查）
     *
     * @param userId     反馈人 ID
     * @param messageIds 消息 ID 列表
     * @return 反馈列表；无数据时为空列表
     */
    List<ChatFeedback> listByUserAndMessageIds(@Param("userId") Long userId,
                                               @Param("messageIds") List<Long> messageIds);

    /**
     * 新增一条反馈
     *
     * @param feedback 反馈实体
     * @return 影响行数
     */
    int saveFeedback(ChatFeedback feedback);

    /**
     * 修改已有反馈（改主意场景）：rating 与 reason 一起替换
     *
     * @param feedback 只需要 id、rating、reason
     * @return 影响行数
     */
    int updateFeedback(ChatFeedback feedback);
}
