package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 角色新增 / 修改请求
 *
 * <p><b>roleKey 为什么创建后不允许改</b>：roleKey 是代码与数据之间的契约——
 * JWT 里存的是它，前端 {@code isAdmin} 判断的是它，{@code default-role-code}
 * 配置引用的还是它。改了 roleKey，所有历史 Token 里的角色就悬空了。
 * 所以编辑角色时后端直接忽略这个字段（前端也置灰）。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RoleRequest {

    @NotBlank(message = "角色名称不能为空")
    @Size(max = 50, message = "角色名称最长 50 字")
    private String roleName;

    /** 角色标识，仅新增时生效，如 ADMIN / USER / AUDITOR */
    @NotBlank(message = "角色标识不能为空")
    @Pattern(regexp = "^[A-Z][A-Z0-9_]{1,49}$", message = "角色标识须为大写字母开头，只含大写字母/数字/下划线")
    private String roleKey;

    /** 数据范围：1全部 2本部门 3仅本人 */
    private Integer dataScope;

    private Integer sort;

    /** 0正常 1停用 */
    private Integer status;

    @Size(max = 500, message = "备注最长 500 字")
    private String remark;
}
