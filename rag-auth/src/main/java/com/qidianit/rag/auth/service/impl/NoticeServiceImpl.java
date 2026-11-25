package com.qidianit.rag.auth.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.qidianit.rag.api.common.PageResult;
import com.qidianit.rag.auth.dto.NoticeRequest;
import com.qidianit.rag.auth.entity.SysNotice;
import com.qidianit.rag.auth.mapper.SysNoticeMapper;
import com.qidianit.rag.auth.service.NoticeService;
import com.qidianit.rag.auth.vo.NoticeVO;
import com.qidianit.rag.common.exception.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 公告服务实现
 *
 * @author 戴着假发的程序员
 */
@Service
public class NoticeServiceImpl implements NoticeService {

    private static final Logger log = LoggerFactory.getLogger(NoticeServiceImpl.class);

    /** 0草稿 1已发布 2已下线 */
    private static final int DRAFT = 0;
    private static final int PUBLISHED = 1;
    private static final int OFFLINE = 2;

    /** 前台横幅最多取几条（防止 limit 传个 99999 把接口当全量导出用） */
    private static final int MAX_PUBLISHED_LIMIT = 20;

    private final SysNoticeMapper noticeMapper;

    public NoticeServiceImpl(SysNoticeMapper noticeMapper) {
        this.noticeMapper = noticeMapper;
    }

    @Override
    public PageResult<NoticeVO> pageNotices(long pageNum, long pageSize,
                                            String keyword, Integer publishStatus, Integer noticeType) {
        String kw = StringUtils.hasText(keyword) ? keyword.trim() : null;
        Page<NoticeVO> page = noticeMapper.selectNoticePage(new Page<>(pageNum, pageSize), kw, publishStatus, noticeType);
        return new PageResult<>(page.getCurrent(), page.getSize(), page.getTotal(), page.getRecords());
    }

    @Override
    public NoticeVO detail(Long id) {
        NoticeVO vo = noticeMapper.selectNoticeDetail(id);
        if (vo == null) {
            throw new BizException(404, "公告不存在或已被删除");
        }
        return vo;
    }

    @Override
    public NoticeVO create(NoticeRequest req, Long opUserId) {
        checkTimeWindow(req);

        SysNotice notice = new SysNotice();
        notice.setNoticeTitle(req.getNoticeTitle().trim());
        notice.setNoticeType(req.getNoticeType());
        notice.setNoticeContent(req.getNoticeContent());
        notice.setIsTop(req.getIsTop() == null ? 0 : req.getIsTop());
        notice.setStartTime(req.getStartTime());
        notice.setEndTime(req.getEndTime());
        notice.setRemark(req.getRemark());
        // 新建一律是草稿：创建者不一定有发布权，也不一定想立刻上线
        notice.setPublishStatus(DRAFT);
        notice.setStatus(0);
        notice.setViewCount(0);
        notice.setCreateBy(opUserId);
        noticeMapper.insert(notice);

        log.info("新增公告 id={} title={} op={}", notice.getId(), notice.getNoticeTitle(), opUserId);
        return detail(notice.getId());
    }

    @Override
    public NoticeVO update(Long id, NoticeRequest req, Long opUserId) {
        SysNotice notice = requireNotice(id);
        checkTimeWindow(req);

        if (notice.getPublishStatus() != null && notice.getPublishStatus() == PUBLISHED) {
            // 已发布的公告不在这里拦：允许改错别字是合理需求。
            // 但要提醒调用方——前端会弹一次"该公告已发布，修改立即可见"的确认框。
            log.info("修改已发布公告 id={} op={}", id, opUserId);
        }

        /*
         * 为什么必须用 LambdaUpdateWrapper：
         * startTime / endTime / remark 都是可空列，用户"清空有效期"是正常操作。
         * updateById 的默认字段策略会跳过 null，表现就是"保存了但时间还在"，
         * 而且不报任何错——这类"静默失败"最容易在验收时才被发现。
         */
        noticeMapper.update(null, new LambdaUpdateWrapper<SysNotice>()
                .eq(SysNotice::getId, id)
                .set(SysNotice::getNoticeTitle, req.getNoticeTitle().trim())
                .set(SysNotice::getNoticeType, req.getNoticeType())
                .set(SysNotice::getNoticeContent, req.getNoticeContent())
                .set(SysNotice::getIsTop, req.getIsTop() == null ? notice.getIsTop() : req.getIsTop())
                .set(SysNotice::getStartTime, req.getStartTime())
                .set(SysNotice::getEndTime, req.getEndTime())
                .set(SysNotice::getRemark, req.getRemark())
                .set(SysNotice::getUpdateBy, opUserId));

        log.info("修改公告 id={} title={} op={}", id, req.getNoticeTitle(), opUserId);
        return detail(id);
    }

    @Override
    public void delete(Long id) {
        SysNotice notice = requireNotice(id);
        noticeMapper.deleteById(id);
        log.info("删除公告 id={} title={} publishStatus={}", id, notice.getNoticeTitle(), notice.getPublishStatus());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public NoticeVO changePublishStatus(Long id, Integer targetStatus, Long opUserId) {
        if (targetStatus == null || (targetStatus != PUBLISHED && targetStatus != OFFLINE)) {
            throw new BizException(400, "只支持发布(1)或下线(2)两种操作");
        }
        SysNotice notice = requireNotice(id);
        int current = notice.getPublishStatus() == null ? DRAFT : notice.getPublishStatus();

        if (current == targetStatus) {
            throw new BizException(400, targetStatus == PUBLISHED ? "该公告已是发布状态" : "该公告已是下线状态");
        }

        LambdaUpdateWrapper<SysNotice> uw = new LambdaUpdateWrapper<SysNotice>()
                .eq(SysNotice::getId, id)
                .set(SysNotice::getPublishStatus, targetStatus)
                .set(SysNotice::getUpdateBy, opUserId);

        if (targetStatus == PUBLISHED) {
            // publishTime 只在"首次发布"时写：下线再上线不覆盖，
            // 前台按发布时间排序才是稳定的（否则反复上下线的公告会一直顶在最前）
            if (notice.getPublishTime() == null) {
                uw.set(SysNotice::getPublishTime, LocalDateTime.now());
            }
            uw.set(SysNotice::getPublisherId, opUserId);
        }

        noticeMapper.update(null, uw);
        log.info("公告状态流转 id={} {} -> {} op={}", id, current, targetStatus, opUserId);
        return detail(id);
    }

    @Override
    public List<NoticeVO> listPublished(int limit) {
        int safeLimit = limit <= 0 ? 5 : Math.min(limit, MAX_PUBLISHED_LIMIT);
        List<NoticeVO> list = noticeMapper.selectPublishedNotices(safeLimit);

        /*
         * 浏览计数：简化处理，每展示一次 +1。
         * 生产项目里这么做是错的——同一用户刷新十次就算十次浏览，数据没有意义，
         * 正确做法是按 userId + noticeId 去重（Redis set 或浏览量明细表）。
         * 这里先跑通链路，把"计数的正确性"留作后续优化点，课上明确说明取舍。
         */
        for (NoticeVO vo : list) {
            noticeMapper.increaseViewCount(vo.getId());
        }
        return list;
    }

    // ------------------------------------------------------------ 校验与组装

    private SysNotice requireNotice(Long id) {
        SysNotice notice = noticeMapper.selectById(id);
        if (notice == null) {
            throw new BizException(404, "公告不存在或已被删除");
        }
        return notice;
    }

    /**
     * 有效期校验：结束时间必须晚于开始时间
     *
     * <p>两个都可空（都空=永久有效），只填一个也允许（只限制一头）。
     * 但要拦住 start &gt;= end 这种"永远不会展示"的配置——
     * 不拦的话，发布后前台一条都看不到，排查时最容易被怀疑成"前端没渲染"。
     */
    private void checkTimeWindow(NoticeRequest req) {
        LocalDateTime start = req.getStartTime();
        LocalDateTime end = req.getEndTime();
        if (start != null && end != null && !end.isAfter(start)) {
            throw new BizException(400, "失效时间必须晚于生效时间");
        }
    }
}
