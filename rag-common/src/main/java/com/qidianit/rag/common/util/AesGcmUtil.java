package com.qidianit.rag.common.util;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * API Key 加密。
 *
 * 为什么是 GCM 不是 ECB/CBC：
 *   ECB —— 相同明文得相同密文，一眼看出哪些模型共用同一个 Key；
 *   CBC —— 需要额外传 IV 且不防篡改；
 *   GCM —— 自带完整性校验，密文被改一个字节解密就失败。
 *
 * 存储格式：Base64( IV(12字节) + 密文 + tag(16字节) )
 */
public final class AesGcmUtil {

    private static final String ALGO = "AES/GCM/NoPadding";
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private AesGcmUtil() {}

    private static SecretKey key(String base64Key) {
        byte[] raw = Base64.getDecoder().decode(base64Key);
        if (raw.length != 16 && raw.length != 24 && raw.length != 32) {
            throw new IllegalArgumentException("AES 密钥必须是 16/24/32 字节");
        }
        return new SecretKeySpec(raw, "AES");
    }

    public static String encrypt(String plain, String base64Key) {
        try {
            byte[] iv = new byte[IV_LEN];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance(ALGO);
            c.init(Cipher.ENCRYPT_MODE, key(base64Key), new GCMParameterSpec(TAG_BITS, iv));
            byte[] enc = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + enc.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(enc, 0, out, iv.length, enc.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("加密失败", e);
        }
    }

    public static String decrypt(String cipherText, String base64Key) {
        try {
            byte[] all = Base64.getDecoder().decode(cipherText);
            byte[] iv = Arrays.copyOfRange(all, 0, IV_LEN);
            byte[] enc = Arrays.copyOfRange(all, IV_LEN, all.length);
            Cipher c = Cipher.getInstance(ALGO);
            c.init(Cipher.DECRYPT_MODE, key(base64Key), new GCMParameterSpec(TAG_BITS, iv));
            return new String(c.doFinal(enc), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("解密失败：密钥是否变更过？", e);
        }
    }

    /** 返回给前端时一律打码：sk-abc...wxyz */
    public static String mask(String plain) {
        if (plain == null || plain.length() < 8) return "****";
        return plain.substring(0, 3) + "****" + plain.substring(plain.length() - 4);
    }
}