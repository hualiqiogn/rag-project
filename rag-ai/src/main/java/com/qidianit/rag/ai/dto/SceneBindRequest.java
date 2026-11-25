package com.qidianit.rag.ai.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 场景绑定模型入参
 *
 * @author 戴着假发的程序员
 */
@Data
public class SceneBindRequest {

    /** 场景编码，如 chat */
    @NotBlank(message = "场景不能为空")
    private String scene;

    /** 要绑定的模型主键 */
    @NotNull(message = "模型不能为空")
    private Long modelId;
}
