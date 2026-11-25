package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录请求
 *
 * <p>注意 {@code @Size(max = 50)} 这类上限校验不是"防用户手滑"，
 * 而是防 1MB 的超长字符串把 BCrypt 计算拖成 CPU 炸弹。
 *
 * @author 戴着假发的程序员
 */
@Data
public class LoginRequest {

    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名过长")
    private String username;

    @NotBlank(message = "密码不能为空")
    @Size(max = 64, message = "密码过长")
    private String password;
}
