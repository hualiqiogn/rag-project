package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 前台注册请求
 *
 * <p><b>这个类里绝对不会有 userType</b>——注册出来的账号类型由服务端硬编码为 2（前台用户），
 * 角色也由服务端自动绑 USER。如果哪天有人为了"方便"在这里加一个 userType 字段，
 * 就等于给全网开了一个"自己注册成管理员"的接口。
 *
 * <p>不校验昵称？昵称有默认值：不填就用账号名，注册流程越短转化越好，
 * 这是产品决策，不是技术妥协。
 *
 * @author 戴着假发的程序员
 */
@Data
public class RegisterRequest {

    @NotBlank(message = "账号不能为空")
    @Pattern(regexp = "^[a-zA-Z][a-zA-Z0-9_]{3,19}$",
            message = "账号必须字母开头，4~20 位字母/数字/下划线")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度需在 6~32 位之间")
    private String password;

    @Size(max = 50, message = "昵称过长")
    private String nickname;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱过长")
    private String email;

    @Pattern(regexp = "^$|^1[3-9]\\d{9}$", message = "手机号格式不正确")
    private String phone;
}
