package com.qidianit.rag.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.auth.entity.SysNotice;
import com.qidianit.rag.auth.vo.NoticeVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 公告 Mapper
 *
 * @author 戴着假发的程序员
 */
@Mapper
public interface SysNoticeMapper extends BaseMapper<SysNotice> {

    /**
     * 后台分页查公告（按发布状态、类型筛选）
     */
    Page<NoticeVO> selectNoticePage(Page<NoticeVO> page,
                                    @Param("keyword") String keyword,
                                    @Param("publishStatus") Integer publishStatus,
                                    @Param("noticeType") Integer noticeType);

    /**
     * 按 ID 查详情（带发布人昵称）
     */
    NoticeVO selectNoticeDetail(@Param("id") Long id);

    /**
     * 前台可见公告：已发布 + 在有效期内 + 未删除，置顶优先、发布时间倒序
     *
     * @param limit 最多取几条（前台横幅只展示最新几条）
     */
    List<NoticeVO> selectPublishedNotices(@Param("limit") int limit);

    /**
     * 浏览次数 +1（前台每展示一次调用一次）
     *
     * <p>用数据库自增而不是"查出来 +1 再更新"：后者在并发下会丢计数，
     * 这是最经典的丢失更新场景，课上可以直接用 SQL 演示。
     */
    int increaseViewCount(@Param("id") Long id);
}
