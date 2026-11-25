package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * 场景内模型排序入参
 *
 * <p>整串 ID 一起提交，而不是"上移一位 / 下移一位"这类单步接口：
 * 前端拖拽一次可能跨好几个位置，单步接口要发多次请求，
 * 中间任何一次失败都会让顺序停在半路。整串覆盖写是幂等的。
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneSortRequest {

    /** 场景编码 */
    @NotBlank(message = "场景不能为空")
    private String scene;

    /** 排好序的模型主键列表，下标 + 1 即新的 sort */
    @NotEmpty(message = "排序列表不能为空")
    private List<Long> modelIds;
}
