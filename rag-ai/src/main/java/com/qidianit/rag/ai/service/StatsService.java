package com.qidianit.rag.ai.service;

import com.qidianit.rag.ai.vo.ModelStatsVO;
import com.qidianit.rag.ai.vo.OverviewVO;
import com.qidianit.rag.ai.vo.NoAnswerVO;
import com.qidianit.rag.ai.vo.SceneShareVO;
import com.qidianit.rag.ai.vo.SceneStatsVO;
import com.qidianit.rag.ai.vo.SessionStatsVO;
import com.qidianit.rag.ai.vo.TrendVO;

import java.util.List;

/**
 * 统计服务（只读聚合）
 *
 * <p>数据只有两张表：ai_call_log（调用明细）+ chat_message（业务结果）。
 * 不建统计中间表——数据量到百万行之前，聚合查询都在毫秒级，
 * 提前建表是过度设计。
 *
 * @author 戴着假发的程序员
 */
public interface StatsService {

    /**
     * 总览：今日/累计提问、token、调用、失败率、命中率、TOP 模型
     *
     * @return 总览 VO
     */
    OverviewVO overview();

    /**
     * 近 N 天趋势（提问 / 调用 / token / 失败）
     *
     * <p>后端已把缺失日期补零——前端按返回顺序画，不要再自己补日期。
     *
     * @param days 天数（7/14/30），越界收敛到 1~90
     * @return 趋势列表，按日期升序
     */
    List<TrendVO> trend(int days);

    /**
     * 场景调用占比（按 token）
     *
     * @return 场景列表，token 降序
     */
    List<SceneShareVO> sceneShare();

    /**
     * 无答案问题 TOP（默认 20 条，越界收敛到 1~50）
     *
     * @param limit 条数
     * @return 按提问次数降序
     */
    List<NoAnswerVO> noAnswerTop(int limit);

    /**
     * 模型用量明细（调用数降序）
     *
     * @return 每个模型的调用数 / 失败数 / token / 平均耗时
     */
    List<ModelStatsVO> modelStats();

    /**
     * 会话活跃度（近 30 天，按天）
     *
     * @return 日期升序，缺失日期补零
     */
    List<SessionStatsVO> sessionStats();

    /**
     * 场景 x 模型用量明细
     *
     * @return token 降序
     */
    List<SceneStatsVO> sceneStats();
}
