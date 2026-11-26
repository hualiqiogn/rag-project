package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.entity.ChatMessage;
import com.qidianit.rag.ai.vo.AdminMessageVO;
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

    /**
     * 回写意图与改写结果
     *
     * <p>意图和改写结果是"分类完之后才知道"的，而用户消息必须先落库（不能丢提问），
     * 所以这里补一条 UPDATE 而不是把两列塞进 insert：分类可能调模型、可能超时，
     * 先落库才能保证"用户在页面上发的每一句都在库里"。
     *
     * @param message 只需要 id、intent、rewrittenQuery 三个字段
     * @return 影响行数
     */
    int updateIntent(ChatMessage message);

    /**
     * 按主键取消息并校验归属（messageId + sessionId + userId 三重条件都在 where 里）
     *
     * <p>反馈这类"拿消息 ID 当入参"的功能必须用它：三个条件对不上就当不存在，
     * 别人拿脚本批量给任何 messageId 点踩的请求在这里全部落空——
     * 统计大屏的数据就是靠这一条 where 保住不被投毒的。
     *
     * @param messageId 消息主键
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @return 消息实体；归属对不上或不存在返回 null
     */
    ChatMessage getByIdAndSessionAndUser(@Param("messageId") Long messageId,
                                         @Param("sessionId") String sessionId,
                                         @Param("userId") Long userId);

    /**
     * 管理端跨用户分页查消息，反馈按消息聚合为一行
     *
     * <p>意图/审核状态是管理端复盘意图分流与 L1/L2 审核效果的主要数据源；
     * 反馈走聚合子查询（赞数/踩数/踩的原因），避免一对多 join 把分页行数撑爆。
     *
     * @param page     分页参数（插件拦截改写）
     * @param sessionId 会话业务 ID 精确匹配，可空
     * @param userId   按用户过滤，可空
     * @param msgRole  按角色过滤：user / assistant / system，可空
     * @param intent   按意图过滤：kb_qa / chitchat / oos / clarify，可空
     * @return 分页结果
     */
    IPage<AdminMessageVO> listAdmin(IPage<AdminMessageVO> page,
                                    @Param("sessionId") String sessionId,
                                    @Param("userId") Long userId,
                                    @Param("msgRole") String msgRole,
                                    @Param("intent") String intent);

}
