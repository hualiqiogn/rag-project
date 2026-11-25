package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 字典项新增 / 修改请求
 *
 * <p>{@code dictType} 也放在请求体里而不是从路径取：
 * 新增时它决定"插到哪个字典下"，修改时用来校验"不许把字典项搬到别的类型"。
 * 修改接口会用它做一致性检查，不信任前端传的值。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DictItemRequest {

    @NotBlank(message = "所属字典不能为空")
    private String dictType;

    @NotBlank(message = "字典标签不能为空")
    @Size(max = 100, message = "字典标签最长 100 字")
    private String itemLabel;

    @NotBlank(message = "字典键值不能为空")
    @Size(max = 100, message = "字典键值最长 100 字")
    private String itemValue;

    /** el-tag 配色，可空：success / info / warning / danger / primary */
    private String tagType;

    private Integer sort;

    /** 0否 1是 */
    private Integer isDefault;

    /** 0正常 1停用 */
    private Integer status;

    @Size(max = 500, message = "备注最长 500 字")
    private String remark;
}
