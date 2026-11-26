package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 部门新增 / 修改请求
 *
 * <p>ancestors 不让前端传——祖级路径是服务端按 parentId 推导的，
 * 前端能改它等于能绕过树结构一致性。
 *
 * @author 戴着假发的程序员
 */
@Data
public class DeptRequest {

    /** 上级部门 ID，0 = 根部门 */
    private Long parentId;

    /** 部门名称 */
    @NotBlank(message = "部门名称不能为空")
    @Size(max = 50, message = "部门名称不能超过 50 字")
    private String deptName;

    /** 负责人 */
    @Size(max = 50, message = "负责人不能超过 50 字")
    private String leader;

    /** 联系电话 */
    @Size(max = 20, message = "联系电话不能超过 20 字")
    private String phone;

    /** 邮箱 */
    @Size(max = 100, message = "邮箱不能超过 100 字")
    private String email;

    /** 显示顺序 */
    private Integer sort;

    /** 状态：0 正常 1 停用 */
    private Integer status;
}
