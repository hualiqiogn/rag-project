package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 改密码请求
 *
 * <p>一个类覆盖两个场景，区别在于 {@code oldPassword} 是否为空：
 * <ul>
 *   <li><b>本人修改</b>（{@code PUT /auth/me/password}）：必须提供旧密码，
 *       否则 Token 被盗后攻击者可以直接改密码把主人踢出去；</li>
 *   <li><b>管理员重置</b>（{@code PUT /auth/users/{id}/password}）：不需要旧密码
 *       （管理员本来也不知道），但要校验操作者有过 {@code sys:user:resetPwd} 权限。</li>
 * </ul>
 *
 * @author 戴着假发的程序员
 */
@Data
public class PasswordRequest {

    /** 本人修改时必填，管理员重置时留空 */
    @Size(max = 64, message = "原密码过长")
    private String oldPassword;

    @NotBlank(message = "新密码不能为空")
    @Size(min = 6, max = 32, message = "密码长度需在 6~32 位之间")
    private String newPassword;
}
