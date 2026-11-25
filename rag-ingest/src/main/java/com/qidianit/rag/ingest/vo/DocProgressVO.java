package com.qidianit.rag.ingest.vo;

import lombok.Data;

/**
 * 文档处理进度（轮询专用，轻量）
 *
 * <p><b>为什么不让前端轮询 {@code /page} 再自己算进度</b>：
 * <ol>
 *   <li>列表接口一次要读整页文档的展示字段（含 join 知识库），为了看状态变化
 *       每 2 秒拉一遍，带宽和数据库都白烧；</li>
 *   <li>更重要的是<b>语义</b>：{@code status → 中文名 → 进度} 属于状态机的知识，
 *       归后端。放到前端意味着将来加一个状态要改两处，而漏改的那处只会显示"未知"；</li>
 *   <li>轮询只传当前页的 {@code ids}，响应就四个有效字段，1 秒一次也不心疼。</li>
 * </ol>
 *
 * <p><b>为什么没有 docName / fileSize</b>：进度是"给已有列表补状态"，
 * 文档名列表页本来就有。VO 只放会变的东西。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DocProgressVO {

    private Long id;

    /** 0待处理 1解析中 2清洗/分块中 3向量化中 4完成 5失败 */
    private Integer status;

    /** 状态中文名，来自 {@code DocStatusEnum.getLabel()}，前端直接展示 */
    private String statusName;

    /**
     * 阶段进度 0~100
     *
     * <p>这是阶段权重不是真实百分比，理由见 {@code DocStatusEnum} 的类注释。
     */
    private Integer progress;

    /** 已生成块数，完成时才有值 */
    private Integer chunkCount;

    /** 失败原因，仅 status = 5 时有值 */
    private String errorMsg;
}
