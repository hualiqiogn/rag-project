package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 字典类型新增 / 修改请求
 *
 * @author 戴着假发的程序员
 */
@Data
public class DictTypeRequest {

    @NotBlank(message = "字典名称不能为空")
    @Size(max = 100, message = "字典名称最长 100 字")
    private String dictName;

    /**
     * 字典编码
     *
     * <p>限定小写字母开头 + 小写字母/数字/下划线：编码会直接出现在前端
     * 请求路径里（{@code /auth/dicts/items/sys_user_gender}），
     * 大写和特殊字符容易在各类客户端里被转义或大小写折叠，<b>从源头限死最省事</b>。
     * 编辑时后端会忽略该字段（创建后不可改）。
     */
    @NotBlank(message = "字典编码不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9_]{1,99}$", message = "字典编码须为小写字母开头，只含小写字母/数字/下划线")
    private String dictType;

    /** 0正常 1停用 */
    private Integer status;

    @Size(max = 500, message = "备注最长 500 字")
    private String remark;
}
