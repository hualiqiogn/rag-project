package com.qidianit.rag.ai.controller;

import com.qidianit.rag.ai.service.StatsService;
import com.qidianit.rag.ai.vo.ModelStatsVO;
import com.qidianit.rag.ai.vo.OverviewVO;
import com.qidianit.rag.ai.vo.NoAnswerVO;
import com.qidianit.rag.ai.vo.SceneShareVO;
import com.qidianit.rag.ai.vo.SceneStatsVO;
import com.qidianit.rag.ai.vo.SessionStatsVO;
import com.qidianit.rag.ai.vo.TrendVO;
import com.qidianit.rag.common.result.R;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 统计大屏接口（只读聚合）
 *
 * <p>三个端点对应大屏的三个区块：总览卡 / 趋势图 / 场景饼图。
 * 全是 GET，前端 Promise 并行拉，单个失败不影响其他区块。
 *
 * @author 戴着假发的程序员
 */
@RestController
@RequestMapping("/ai/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /**
     * 总览：今日/累计提问、token、调用、失败率、命中率、TOP 模型
     *
     * @return 总览 VO
     */
    @GetMapping("/overview")
    public R<OverviewVO> overview() {
        return R.ok(statsService.overview());
    }

    /**
     * 近 N 天趋势
     *
     * @param days 天数（7/14/30），越界收敛到 1~90
     * @return 趋势列表，缺失日期已补零，按日期升序
     */
    @GetMapping("/trend")
    public R<List<TrendVO>> trend(@RequestParam(defaultValue = "14") int days) {
        return R.ok(statsService.trend(days));
    }

    /**
     * 场景调用占比（按 token）
     *
     * @return 场景列表
     */
    @GetMapping("/scene-share")
    public R<List<SceneShareVO>> sceneShare() {
        return R.ok(statsService.sceneShare());
    }

    /**
     * 无答案问题 TOP：用户反复问、库里查不到的问题清单
     *
     * <p>这是统计里唯一"指着它干活"的接口——清单上的每一行都对应一次
     * 补文档或调分块的决策，不是摆着好看的大盘数字。
     *
     * @param limit 条数，默认 20
     * @return 按提问次数降序
     */
    @GetMapping("/no-answer-top")
    public R<List<NoAnswerVO>> noAnswerTop(@RequestParam(defaultValue = "20") int limit) {
        return R.ok(statsService.noAnswerTop(limit));
    }

    /**
     * 模型用量明细（按调用数降序）
     *
     * @return 每个模型的调用/失败/token/平均耗时
     */
    @GetMapping("/models")
    public R<List<ModelStatsVO>> modelStats() {
        return R.ok(statsService.modelStats());
    }

    /**
     * 会话活跃度（近 30 天按天）
     *
     * @return 日期升序，缺失日期补零
     */
    @GetMapping("/sessions")
    public R<List<SessionStatsVO>> sessionStats() {
        return R.ok(statsService.sessionStats());
    }

    /**
     * 场景 x 模型用量明细（按 token 降序）
     *
     * @return 场景与模型的交叉统计
     */
    @GetMapping("/scenes")
    public R<List<SceneStatsVO>> sceneStats() {
        return R.ok(statsService.sceneStats());
    }
}
