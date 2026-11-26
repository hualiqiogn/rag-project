package com.qidianit.rag.ai.support;

import com.qidianit.rag.ai.vo.RetrievalChunkVO;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * RRF（Reciprocal Rank Fusion，倒数排名融合）。
 *
 * <p><b>为什么不能直接比相似度分数</b>：多路的分数来自不同的向量比较，
 * 量纲完全不可比——短句、术语集中的问句相似度天然偏高，措辞差异大的偏低。
 * 直接按分数合并，等于用两把刻度不同的尺子量身高。
 *
 * <p>RRF 只比名次不比分数：{@code score(d) = Σ 1/(k + rank_i(d))}。
 * k=60 是论文经验值——k 越大名次间差距越平滑，不迷信任何一路的第一名。
 *
 * <p>隐含价值：同一个块被多路同时召回时分数累加，会自然排到最前面——
 * <b>多路共识即高相关</b>。一个块能同时回答两个子问题，它就是最该被引用的。
 *
 * @author 戴着假发的程序员
 */
@Component
public class RrfMerger {

    /** 平滑常数：论文经验值，含义是"名次间的差距要平滑" */
    private static final int K = 60;

    /**
     * 融合多路召回结果
     *
     * <p>按 chunkId 去重：重复出现的块分数累加，原始相似度取各路中的最大值
     * （展示用，取最大才不亏待它）；排序分统一写进 {@code rankScore}，
     * 与 {@code score}（展示分）严格分离。
     *
     * @param routes 各路召回结果，顺序不限；每一路内部必须已按相似度倒序
     * @return 融合后的列表，按 RRF 分倒序；无输入时为空列表
     */
    public List<RetrievalChunkVO> merge(List<List<RetrievalChunkVO>> routes) {
        if (routes == null || routes.isEmpty()) {
            return List.of();
        }
        // chunkId -> [累加 RRF 分, 该块在各路中的最高原始相似度]
        Map<Long, double[]> accumulator = new HashMap<>();
        Map<Long, RetrievalChunkVO> chunks = new HashMap<>();

        for (List<RetrievalChunkVO> route : routes) {
            if (route == null) {
                continue;
            }
            for (int i = 0; i < route.size(); i++) {
                RetrievalChunkVO chunk = route.get(i);
                if (chunk == null || chunk.getChunkId() == null) {
                    continue;
                }
                double[] acc = accumulator.computeIfAbsent(chunk.getChunkId(),
                        id -> new double[2]);
                // rank 从 1 开始：第 1 名贡献 1/(60+1)
                acc[0] += 1.0 / (K + i + 1);
                if (chunk.getScore() != null && chunk.getScore() > acc[1]) {
                    acc[1] = chunk.getScore();
                }
                chunks.putIfAbsent(chunk.getChunkId(), chunk);
            }
        }

        List<RetrievalChunkVO> fused = new ArrayList<>(accumulator.size());
        for (Map.Entry<Long, double[]> entry : accumulator.entrySet()) {
            RetrievalChunkVO chunk = chunks.get(entry.getKey());
            // rankScore 是内部排序依据；score 是展示分，取各路最高相似度。
            // acc[1] 上面算出来了就必须写回，否则同一块被多路召回时
            // 展示分只留第一路的值，与"取最大才不亏待它"的契约不符。
            double[] acc = entry.getValue();
            if (acc[1] > 0) {
                chunk.setScore(acc[1]);
            }
            chunk.setRankScore(acc[0]);
            fused.add(chunk);
        }
        fused.sort((a, b) -> Double.compare(b.getRankScore(), a.getRankScore()));
        return fused;
    }
}
