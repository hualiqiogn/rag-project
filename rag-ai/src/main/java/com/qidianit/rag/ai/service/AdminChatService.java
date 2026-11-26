package com.qidianit.rag.ai.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.qidianit.rag.ai.vo.AdminMessageVO;
import com.qidianit.rag.ai.vo.AdminSessionVO;

/**
 * 会话/消息管理端查询服务（只读）
 *
 * <p>管理端与用户侧 {@code SessionService} 的分野：这边跨用户、可筛选、可翻页，
 * 只提供"复盘数据"，不提供任何写操作——改别人的会话在管理场景里也是红线。
 *
 * @author 戴着假发的程序员
 */
public interface AdminChatService {

    /**
     * 分页查全部用户的会话
     *
     * @param pageNum  页码，从 1 开始
     * @param pageSize 每页条数
     * @param keyword  标题或会话 ID 模糊匹配，可空
     * @param userId   按用户过滤，可空
     * @param deleted  删除状态过滤：0 未删 1 已删，空不过滤
     * @return 分页结果
     */
    IPage<AdminSessionVO> pageSession(long pageNum, long pageSize,
                                      String keyword, Long userId, Integer deleted);

    /**
     * 分页查消息明细（可按会话/用户/角色/意图过滤），反馈聚合为赞数/踩数/原因
     *
     * @param pageNum   页码，从 1 开始
     * @param pageSize  每页条数
     * @param sessionId 会话业务 ID 精确匹配，可空
     * @param userId    按用户过滤，可空
     * @param msgRole   按角色过滤，可空
     * @param intent    按意图过滤，可空
     * @return 分页结果
     */
    IPage<AdminMessageVO> pageMessage(long pageNum, long pageSize,
                                      String sessionId, Long userId,
                                      String msgRole, String intent);
}
