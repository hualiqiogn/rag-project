package com.qidianit.rag.auth.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

/**
 * 刷新令牌请求
 *
 * @author 戴着假发的程序员
 */
@Data
public class RefreshTokenRequest {

    /** 登录时下发的刷新令牌 */
    @NotBlank(message = "刷新令牌不能为空")
    private String refreshToken;
}
