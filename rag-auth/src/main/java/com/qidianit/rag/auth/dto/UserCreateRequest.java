package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 后台新增用户的请求
 *
 * <p><b>这里没有 userType 字段，是故意的</b>：后台建号固定是「后台管理用户」，
 * 类型由服务端写死。凡是"类型/角色/权限"这类决定能力的字段，都不能由调用方指定，
 * 这是本项目最重要的一条安全约定。
 *
 * <p>前台注册用的是另一个 DTO（{@link RegisterRequest}）——字段更少、校验更严，
 * 两个场景的契约不该混在一张表单里。
 *
 * @author 戴着假发的程序员
 */
@Data
public class UserCreateRequest {

    @NotBlank(message = "登录账号不能为空")
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{3,19}$",
            message = "账号必须字母开头，4~20 位字母/数字/下划线")
    private String username;

    @NotBlank(message = "初始密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度需在 6~32 位之间")
    private String password;

    @NotBlank(message = "昵称不能为空")
    @Size(max = 50, message = "昵称过长")
    private String nickname;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱过长")
    private String email;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;

    /** 0未知 1男 2女 */
    private Integer gender = 0;

    /** 后台用户必填部门 */
    private Long deptId;

    /** 0正常 1禁用 */
    private Integer status = 0;

    @Size(max = 500, message = "备注过长")
    private String remark;

    /** 分配的角色 ID，至少一个，否则新账号登录会卡在"尚未分配角色" */
    private List<Long> roleIds;
}
