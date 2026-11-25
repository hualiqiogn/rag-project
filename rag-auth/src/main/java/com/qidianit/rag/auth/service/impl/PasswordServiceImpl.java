package com.qidianit.rag.auth.service.impl;

import com.qidianit.rag.auth.service.PasswordService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 密码服务实现（BCrypt）
 *
 * <p>{@code BCryptPasswordEncoder} 默认强度 10（2^10 次迭代），
 * 单次校验约 50~80ms——这个"慢"是刻意的，用来抬高离线爆破成本。
 * 课上可以现场把强度改成 4 演示快慢差别，但别上线。
 *
 * @author 戴着假发的程序员
 */
@Service
public class PasswordServiceImpl implements PasswordService {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Override
    public String encode(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String encodedPassword) {
        // 密文为空时直接返回 false，避免 BCrypt 抛 IllegalArgumentException
        if (rawPassword == null || encodedPassword == null || encodedPassword.isBlank()) {
            return false;
        }
        return encoder.matches(rawPassword, encodedPassword);
    }
}
