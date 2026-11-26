package com.qidianit.rag.ai.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.entity.ChatSession;
import com.qidianit.rag.ai.vo.AdminSessionVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 会话 Mapper（chat_session，MySQL 主库）
 *
 * <p>方法名按《阿里巴巴 Java 开发手册》：取单个用 {@code get}、取多个用 {@code list}、
 * 新增 {@code save}、修改 {@code update}、删除 {@code remove}。SQL 全部写在
 * {@code resources/mapper/ChatSessionMapper.xml}，接口里不留注解 SQL。
 *
 * <p><b>每个方法都带 userId</b>：会话归属校验不能只靠 Service 层"记得判断"，
 * 把 userId 写进 where 条件，越权在 SQL 层就查不到数据——这是最省心的防线。
 *
 * @author 戴着假发的程序员
 */
public interface ChatSessionMapper {

    /**
     * 按业务 ID + 归属用户查会话
     *
     * @param sessionId 会话业务 ID（UUID）
     * @param userId    当前登录用户
     * @return 会话；不存在、已删除、不属于该用户时返回 null
     */
    ChatSession getBySessionIdAndUser(@Param("sessionId") String sessionId, @Param("userId") Long userId);

    /**
     * 查用户的会话列表，按最后消息时间倒序
     *
     * @param userId 当前登录用户
     * @param limit  最多返回条数
     * @return 会话列表，无数据时为空列表
     */
    List<ChatSession> listByUserId(@Param("userId") Long userId, @Param("limit") int limit);

    /**
     * 新建会话
     *
     * @param session 会话实体，插入后回填自增主键
     * @return 影响行数
     */
    int saveSession(ChatSession session);

    /**
     * 一问一答后更新会话统计
     *
     * <p>一次问答产生两条消息，所以 {@code message_count} 固定 +2；
     * {@code title} 只在首轮问答时传（取首问前 20 字），后续传 null 不覆盖。
     *
     * @param sessionId       会话业务 ID
     * @param userId          当前登录用户
     * @param title           会话标题，仅首轮传值
     * @param lastMessageTime 最后一条消息时间
     * @return 影响行数
     */
    int updateAfterMessage(@Param("sessionId") String sessionId,
                           @Param("userId") Long userId,
                           @Param("title") String title,
                           @Param("lastMessageTime") LocalDateTime lastMessageTime);

    /**
     * 逻辑删除会话
     *
     * @param sessionId 会话业务 ID
     * @param userId    当前登录用户
     * @return 影响行数；0 表示不存在或不属于该用户
     */
    int removeBySessionIdAndUser(@Param("sessionId") String sessionId, @Param("userId") Long userId);

    /**
     * 管理端跨用户分页查会话
     *
     * <p>与业务查询最大的不同：<b>where 里没有 user_id 归属校验</b>——
     * 这是给管理员复盘全库会话用的只读接口，身份校验由网关 JWT 负责。
     * 分页由 MyBatis-Plus 插件在 SQL 外自动加 limit 与 count。
     *
     * @param page     分页参数（插件拦截改写）
     * @param keyword  标题或会话 ID 模糊匹配，可空
     * @param userId   按用户过滤，可空
     * @param deleted  删除状态过滤：0 未删 1 已删，空不过滤
     * @return 分页结果
     */
    IPage<AdminSessionVO> listAdmin(IPage<AdminSessionVO> page,
                                    @Param("keyword") String keyword,
                                    @Param("userId") Long userId,
                                    @Param("deleted") Integer deleted);
}
