package com.qidianit.rag.ingest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库（表 kb_knowledge）
 *
 * <p>这张表有两类字段性质完全不同，不能一视同仁：
 * <ul>
 *   <li><b>可编辑</b>：kb_name、description、chunk_size、chunk_overlap、status；</li>
 *   <li><b>建库即定型</b>：kb_code、embedding_model、dimension。</li>
 * </ul>
 *
 * <p>后一组不是"懒得做编辑"，而是改了会出事：
 * {@code kb_code} 是对外标识（检索接口、MCP 工具按它引用），改了等于把调用方全断掉；
 * {@code embedding_model} + {@code dimension} 决定了已入库向量的维度，
 * 换成别的模型后新旧向量没法算距离（维度不同直接报错），
 * 唯一正确的做法是新建一个库重新灌数据。
 *
 * <p>doc_count / chunk_count 是冗余统计列，只为列表页免掉 count(*)，
 * 由写入方维护（采集写文档时 +1），不是靠定时任务回算。
 *
 * @author 戴着假发的程序员
 */
@Data
@TableName("kb_knowledge")
public class KbKnowledge {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 知识库名称，如「医疗文献库」 */
    private String kbName;

    /** 知识库编码，全局唯一，正式环境里用它代替 id 对外 */
    private String kbCode;

    private String description;

    /** 建库时选定的向量模型，换模型必须重建索引 */
    private String embeddingModel;

    /** 向量维度，必须与 kb_chunk.embedding 的维度一致（本项目 1024） */
    private Integer dimension;

    /** 分块大小（字符数），本库所有文档按此策略切分 */
    private Integer chunkSize;

    /** 块间重叠字符数，防止一句话被切断导致语义丢失 */
    private Integer chunkOverlap;

    /** 文档数（冗余统计，列表页免 count） */
    private Integer docCount;

    /** 分块数（冗余统计） */
    private Integer chunkCount;

    /** 0正常 1停用 */
    private Integer status;

    /** 归属人，当前取创建人 */
    private Long ownerId;

    /** 逻辑删除：0未删 1已删 */
    private Integer deleted;

    private Long createBy;
    private LocalDateTime createTime;
    private Long updateBy;
    private LocalDateTime updateTime;
}
