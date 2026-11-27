package com.qidianit.rag.ai.service.impl;

import com.qidianit.rag.ai.enums.SceneTypeEnum;
import com.qidianit.rag.ai.mapper.StatsMapper;
import com.qidianit.rag.ai.service.StatsService;
import com.qidianit.rag.ai.vo.ModelStatsVO;
import com.qidianit.rag.ai.vo.OverviewVO;
import com.qidianit.rag.ai.vo.NoAnswerVO;
import com.qidianit.rag.ai.vo.SceneShareVO;
import com.qidianit.rag.ai.vo.SceneStatsVO;
import com.qidianit.rag.ai.vo.SessionStatsVO;
import com.qidianit.rag.ai.vo.TrendVO;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 统计服务实现：SQL 只做分组聚合，口径计算（比率、补零、名称映射）全在 Java
 *
 * <p><b>为什么补零在 Service 而不是 SQL</b>：日历表数据库里没有，
 * 用递归 CTE 补日期可读性差还锁死方言。查出来有数据的日期，
 * Java 里按日期区间逐个填 0——直观、可控、好测。
 *
 * @author 戴着假发的程序员
 */
@Service
public class StatsServiceImpl implements StatsService {

    /** 无答案 TOP 的条数上限：清单太长就没人在看了 */
    private static final int MAX_NO_ANSWER_LIMIT = 50;

    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 模型排行条数：大屏只放得下 5 条 */
    private static final int TOP_MODEL_LIMIT = 5;

    /** trend 天数上限：再多图表也画不下，防恶意传参拉爆内存 */
    private static final int MAX_TREND_DAYS = 90;

    private final StatsMapper statsMapper;

    public StatsServiceImpl(StatsMapper statsMapper) {
        this.statsMapper = statsMapper;
    }

    /**
     * 总览
     *
     * @return 总览 VO
     */
    @Override
    public OverviewVO overview() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        OverviewVO vo = new OverviewVO();
        vo.setTodayQuestions(statsMapper.countQuestions(todayStart));
        vo.setTotalQuestions(statsMapper.countQuestions(null));
        vo.setTodayTokens(statsMapper.sumTokens(todayStart));
        vo.setTotalTokens(statsMapper.sumTokens(null));
        vo.setTodayCalls(statsMapper.countCalls(todayStart));
        vo.setTotalCalls(statsMapper.countCalls(null));
        vo.setTodayFailCalls(statsMapper.countFailCalls(todayStart));
        vo.setFailRate(rate(vo.getTodayFailCalls(), vo.getTodayCalls()));
        Long avgCost = statsMapper.avgCostMillis();
        vo.setAvgCostMillis(avgCost == null ? 0L : Math.round(avgCost));
        vo.setKbQaCount(statsMapper.countKbQaAnswers());
        vo.setNoAnswerCount(statsMapper.countNoAnswerAnswers());
        vo.setHitRate(rate(vo.getKbQaCount() - vo.getNoAnswerCount(), vo.getKbQaCount()));
        vo.setTopModels(statsMapper.listTopModels(TOP_MODEL_LIMIT));
        return vo;
    }

    /**
     * 近 N 天趋势，缺失日期补零
     *
     * @param days 天数
     * @return 趋势列表
     */
    @Override
    public List<TrendVO> trend(int days) {
        int safeDays = Math.min(Math.max(days, 1), MAX_TREND_DAYS);
        LocalDate startDate = LocalDate.now().minusDays(safeDays - 1L);
        LocalDateTime start = startDate.atStartOfDay();

        // 两张表各查各的，按日期合并——SQL 里 join 日期会丢掉单边无数据的日期
        Map<String, TrendVO> byDate = new HashMap<>(safeDays * 2);
        for (TrendVO question : statsMapper.listQuestionTrend(start)) {
            byDate.computeIfAbsent(question.getDate(), k -> question).setQuestions(question.getQuestions());
        }
        for (TrendVO call : statsMapper.listCallTrend(start)) {
            TrendVO merged = byDate.get(call.getDate());
            if (merged == null) {
                merged = new TrendVO();
                merged.setDate(call.getDate());
                merged.setQuestions(0L);
                byDate.put(call.getDate(), merged);
            } else if (merged.getQuestions() == null) {
                merged.setQuestions(0L);
            }
            merged.setCalls(call.getCalls());
            merged.setTokens(call.getTokens());
            merged.setFailCalls(call.getFailCalls());
        }

        // 按日期区间逐天补零：库里当天没数据也要返回一行，前端 x 轴才连续
        List<TrendVO> result = new ArrayList<>(safeDays);
        for (int i = 0; i < safeDays; i++) {
            String date = startDate.plusDays(i).format(DATE_FORMAT);
            TrendVO point = byDate.get(date);
            if (point == null) {
                point = new TrendVO();
                point.setDate(date);
            }
            // 四个字段统一兜底为 0：单边有数据的日期另一侧是 null，直接进 JSON 前端图表会断
            point.setDate(date);
            point.setQuestions(point.getQuestions() == null ? 0L : point.getQuestions());
            point.setCalls(point.getCalls() == null ? 0L : point.getCalls());
            point.setTokens(point.getTokens() == null ? 0L : point.getTokens());
            point.setFailCalls(point.getFailCalls() == null ? 0L : point.getFailCalls());
            result.add(point);
        }
        return result;
    }

    /**
     * 场景占比：sceneName 与 percent 在这里算，SQL 只给原始计数
     *
     * @return 场景列表
     */
    @Override
    public List<SceneShareVO> sceneShare() {
        List<SceneShareVO> list = statsMapper.listSceneShare();
        long totalTokens = 0;
        for (SceneShareVO item : list) {
            totalTokens += item.getTokens() == null ? 0 : item.getTokens();
        }
        for (SceneShareVO item : list) {
            SceneTypeEnum scene = SceneTypeEnum.of(item.getScene());
            item.setSceneName(scene == null ? item.getScene() : scene.getLabel());
            long calls = item.getCalls() == null ? 0 : item.getCalls();
            long tokens = item.getTokens() == null ? 0 : item.getTokens();
            item.setAvgTokens(calls == 0 ? 0L : Math.round((double) tokens / calls));
            // 全场景都为 0 时 percent 全 0：分母为 0 的除法要显式拦，不能交给前端 NaN
            item.setPercent(totalTokens == 0 ? 0.0 : (double) tokens / totalTokens);
        }
        return list;
    }

    /**
     * 无答案问题 TOP：越界收敛，其余交给 SQL 聚合
     *
     * @param limit 条数
     * @return 按提问次数降序
     */
    @Override
    public List<NoAnswerVO> noAnswerTop(int limit) {
        int safe = Math.max(1, Math.min(limit, MAX_NO_ANSWER_LIMIT));
        return statsMapper.listNoAnswerTop(safe);
    }

    /**
     * 模型用量明细：SQL 已聚合，这里只做空值兜底
     *
     * @return 调用数降序
     */
    @Override
    public List<ModelStatsVO> modelStats() {
        List<ModelStatsVO> list = statsMapper.listModelStats();
        for (ModelStatsVO item : list) {
            item.setCalls(item.getCalls() == null ? 0L : item.getCalls());
            item.setFailCalls(item.getFailCalls() == null ? 0L : item.getFailCalls());
            item.setTokens(item.getTokens() == null ? 0L : item.getTokens());
            item.setAvgCostMillis(item.getAvgCostMillis() == null ? 0L : item.getAvgCostMillis());
        }
        return list;
    }

    /**
     * 会话活跃度：近 30 天，缺失日期补零（与 trend 同一口径）
     *
     * @return 日期升序
     */
    @Override
    public List<SessionStatsVO> sessionStats() {
        int safeDays = 30;
        LocalDate startDate = LocalDate.now().minusDays(safeDays - 1L);
        Map<String, SessionStatsVO> byDate = new HashMap<>(safeDays * 2);
        for (SessionStatsVO row : statsMapper.listSessionStats(startDate.atStartOfDay())) {
            byDate.put(row.getDate(), row);
        }
        List<SessionStatsVO> result = new ArrayList<>(safeDays);
        for (int i = 0; i < safeDays; i++) {
            String date = startDate.plusDays(i).format(DATE_FORMAT);
            SessionStatsVO point = byDate.get(date);
            if (point == null) {
                point = new SessionStatsVO();
                point.setDate(date);
            }
            point.setNewSessions(point.getNewSessions() == null ? 0L : point.getNewSessions());
            point.setActiveSessions(point.getActiveSessions() == null ? 0L : point.getActiveSessions());
            point.setMessages(point.getMessages() == null ? 0L : point.getMessages());
            result.add(point);
        }
        return result;
    }

    /**
     * 场景 x 模型用量明细：SQL 已聚合，这里只做空值兜底
     *
     * @return token 降序
     */
    @Override
    public List<SceneStatsVO> sceneStats() {
        List<SceneStatsVO> list = statsMapper.listSceneStats();
        for (SceneStatsVO item : list) {
            item.setCalls(item.getCalls() == null ? 0L : item.getCalls());
            item.setTokens(item.getTokens() == null ? 0L : item.getTokens());
            item.setAvgCostMillis(item.getAvgCostMillis() == null ? 0L : item.getAvgCostMillis());
            SceneTypeEnum scene = SceneTypeEnum.of(item.getScene());
            item.setSceneName(scene == null ? item.getScene() : scene.getLabel());
        }
        return list;
    }

    /**
     * 安全比率：分母为 0 给 0，不让 NaN/Infinity 流进 JSON
     *
     * @param numerator   分子
     * @param denominator 分母
     * @return 比率 0~1
     */
    private double rate(long numerator, long denominator) {
        return denominator == 0 ? 0.0 : (double) numerator / denominator;
    }
}
