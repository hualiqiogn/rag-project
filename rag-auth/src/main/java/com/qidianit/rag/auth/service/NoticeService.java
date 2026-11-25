package com.qidianit.rag.auth.service;

import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.NoticeRequest;
import com.qidianit.rag.auth.vo.NoticeVO;

import java.util.List;

/**
 * 公告服务
 *
 * <p>核心设计：<b>内容编辑</b>和<b>发布状态流转</b>是两个独立动作。
 * 编辑接口永远不改 publishStatus，发布/下线单独走 {@link #changePublishStatus}。
 * 这样"改个错别字顺手把草稿发出去"这种事故在接口层面就不可能发生。
 *
 * <p>状态机（只允许这三条边）：
 * <pre>
 *   0 草稿 --发布--> 1 已发布 --下线--> 2 已下线
 *                      ^                  |
 *                      +---- 重新发布 ----+
 * </pre>
 *
 * @author 戴着假发的程序员
 */
public interface NoticeService {

    PageResult<NoticeVO> pageNotices(long pageNum, long pageSize,
                                     String keyword, Integer publishStatus, Integer noticeType);

    NoticeVO detail(Long id);

    NoticeVO create(NoticeRequest req, Long opUserId);

    NoticeVO update(Long id, NoticeRequest req, Long opUserId);

    void delete(Long id);

    /**
     * 发布 / 下线
     *
     * @param targetStatus 1 发布，2 下线
     */
    NoticeVO changePublishStatus(Long id, Integer targetStatus, Long opUserId);

    /**
     * 前台可见公告（已发布 + 有效期内）
     *
     * @param limit 最多返回条数
     */
    List<NoticeVO> listPublished(int limit);
}
