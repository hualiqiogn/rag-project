package com.qidianit.rag.auth.service;

/**
 * 密码加密与校验契约
 *
 * <p>单独抽出来不是为了"以后换算法"，而是为了让业务代码只依赖
 * {@code encode / matches} 两个动词，不关心底层是 BCrypt、Argon2 还是 SM3。
 * 换算法时只改实现类，{@code AuthServiceImpl} 一行不动。
 *
 * <p>BCrypt 同一明文每次加密结果都不同（内部加盐），验证必须用 {@code matches}
 * 而不是字符串 {@code equals}——这是学生最容易踩的坑。
 *
 * @author 戴着假发的程序员
 */
public interface PasswordService {

    /**
     * 加密明文密码
     *
     * @param rawPassword 明文
     * @return 带随机盐的密文（60 字符），可直接存库
     */
    String encode(String rawPassword);

    /**
     * 校验明文密码与库中密文是否匹配
     *
     * @param rawPassword     用户提交的明文
     * @param encodedPassword 库中存的密文
     * @return 匹配返回 true
     */
    boolean matches(String rawPassword, String encodedPassword);
}
