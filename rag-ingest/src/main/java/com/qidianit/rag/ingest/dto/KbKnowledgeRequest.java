package com.qidianit.rag.ingest.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 知识库新增 / 编辑请求
 *
 * <p>新增与编辑共用一张表单，但字段的"可改范围"并不相同：编辑时
 * {@code kbCode}、{@code embeddingModel}、{@code dimension} 会被服务端忽略
 * （Service 层只把这些列写进 insert，update 语句里没有它们）。
 * 放在同一个 DTO 里而不是拆两个，是因为前端就是同一个弹窗——
 * 拆成两个类只会多一份重复的 8 个字段声明。
 *
 * <p>跨字段的规则（{@code chunkOverlap} 不得超过 {@code chunkSize} 的一半）
 * 没法用字段级注解表达，放在 Service 里校验，错误码统一 400。
 *
 * @author 戴着假发的程序员
 */
@Data
public class KbKnowledgeRequest {

    /**
     * 知识库主键
     *
     * <p><b>只有编辑时才有值</b>：编辑接口是 {@code PUT /ingest/kb}，路径里不带 id
     * （与项目里 PUT /auth/users/{id} 的风格不同），所以目标记录只能从请求体里带。
     * 新增时该字段被忽略——新增永远是一条新记录，不接受调用方指定主键，
     * 否则就是一个"覆盖任意 id 数据"的入口。
     */
    private Long id;

    /**
     * 知识库名称
     *
     * <p>允许中文、空格，不做格式限制——它只是给人看的标签。
     */
    @NotBlank(message = "知识库名称不能为空")
    @Size(max = 100, message = "知识库名称不能超过 100 字")
    private String kbName;

    /**
     * 知识库编码
     *
     * <p>只允许小写字母开头、由小写字母/数字/下划线组成，2~50 位。
     * 限制这么死是因为它会被拼进 URL 和检索参数，出现大写或中划线
     * 在不同客户端里会有转义差异，排查起来很费劲。
     */
    @NotBlank(message = "知识库编码不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9_]{1,49}$",
            message = "编码必须小写字母开头，2~50 位小写字母/数字/下划线")
    private String kbCode;

    @Size(max = 1000, message = "描述不能超过 1000 字")
    private String description;

    /** 向量模型，为空则取数据库默认值 text-embedding-v4 */
    @Size(max = 100, message = "模型名不能超过 100 字")
    private String embeddingModel;

    /** 向量维度，为空则取 1024；与模型绑定，改模型必须新建库 */
    private Integer dimension;

    /** 分块大小（字符数）：太小语义碎，太大检索不精准，100~2000 是实践区间 */
    @NotNull(message = "分块大小不能为空")
    @Min(value = 100, message = "分块大小不能小于 100")
    @Max(value = 2000, message = "分块大小不能大于 2000")
    private Integer chunkSize;

    /** 块间重叠字符数：必须小于分块大小的一半，否则分块会退化成滑动窗口 */
    @NotNull(message = "分块重叠不能为空")
    @Min(value = 0, message = "分块重叠不能小于 0")
    private Integer chunkOverlap;

    /** 0正常 1停用；为空按 0 处理 */
    private Integer status;
}
