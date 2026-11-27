package com.qidianit.rag.ai.mapper;

import com.qidianit.rag.ai.vo.ModelStatsVO;
import com.qidianit.rag.ai.vo.NoAnswerVO;
import com.qidianit.rag.ai.vo.SceneShareVO;
import com.qidianit.rag.ai.vo.SceneStatsVO;
import com.qidianit.rag.ai.vo.SessionStatsVO;
import com.qidianit.rag.ai.vo.TopModelVO;
import com.qidianit.rag.ai.vo.TrendVO;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 统计聚合 Mapper（只读）
 *
 * <p><b>不继承 BaseMapper</b>：这里全是聚合查询，没有一行对应单表 CRUD，
 * 套通用 Mapper 只会得到一堆永远不会被调用的模板方法。
 * 数据源只有两张表：ai_call_log（调用明细）+ chat_message（业务结果）。
 *
 * <p>SQL 全在 XML：聚合口径要反复调（今天算不算、失败算不算调用），
 * 改 XML 不用动 Java。
 *
 * @author 戴着假发的程序员
 */
public interface StatsMapper {

    /**
     * 统计提问数（chat_message 用户消息）
     *
     * @param start 起始时间；null = 全部
     * @return 提问数
     */
    long countQuestions(@Param("start") LocalDateTime start);

    /**
     * 统计 token 消耗合计（ai_call_log）
     *
     * @param start 起始时间；null = 全部
     * @return token 合计
     */
    long sumTokens(@Param("start") LocalDateTime start);

    /**
     * 统计模型调用次数
     *
     * @param start 起始时间；null = 全部
     * @return 调用次数
     */
    long countCalls(@Param("start") LocalDateTime start);

    /**
     * 统计失败调用次数
     *
     * @param start 起始时间；null = 全部
     * @return 失败次数
     */
    long countFailCalls(@Param("start") LocalDateTime start);

    /**
     * 平均调用耗时（毫秒，累计口径）
     *
     * @return 平均耗时；无数据返回 null
     */
    Long avgCostMillis();

    /**
     * 知识问答的成功回答条数
     *
     * @return kb_qa 且 msg_status=0 的 assistant 消息数
     */
    long countKbQaAnswers();

    /**
     * 无引用的知识问答回答条数（召回了 0 块——"查不到"的量化）
     *
     * @return retrieved_chunks 为 '[]' 或 NULL 的 kb_qa assistant 消息数
     */
    long countNoAnswerAnswers();

    /**
     * 模型调用排行（按调用次数倒序）
     *
     * @param limit 条数
     * @return TOP 列表
     */
    List<TopModelVO> listTopModels(@Param("limit") int limit);

    /**
     * 按天统计提问数（chat_message 用户消息）
     *
     * @param start 起始时间
     * @return 有数据的日期列表（缺失日期由 Service 补零）
     */
    List<TrendVO> listQuestionTrend(@Param("start") LocalDateTime start);

    /**
     * 按天统计模型调用（ai_call_log）
     *
     * @param start 起始时间
     * @return 有数据的日期列表（缺失日期由 Service 补零）
     */
    List<TrendVO> listCallTrend(@Param("start") LocalDateTime start);

    /**
     * 按场景聚合调用
     *
     * @return 场景占比列表（percent / sceneName 由 Service 计算）
     */
    List<SceneShareVO> listSceneShare();

    /**
     * 无答案问题 TOP：召回了 0 块的知识问答回答，按用户提问原文聚合
     *
     * @param limit 条数上限
     * @return 按提问次数降序的 TOP 清单
     */
    List<NoAnswerVO> listNoAnswerTop(@Param("limit") int limit);

    /**
     * 按模型聚合用量（管理页表格用，全部模型）
     *
     * @return 调用次数降序
     */
    List<ModelStatsVO> listModelStats();

    /**
     * 按天聚合会话活跃度
     *
     * @param start 起始时间
     * @return 日期升序
     */
    List<SessionStatsVO> listSessionStats(@Param("start") LocalDateTime start);

    /**
     * 按场景 + 模型聚合用量
     *
     * @return token 降序
     */
    List<SceneStatsVO> listSceneStats();
}
