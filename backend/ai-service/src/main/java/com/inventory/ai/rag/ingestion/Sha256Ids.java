package com.inventory.ai.rag.ingestion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 生成稳定知识切片 ID 所需的 SHA-256 摘要。
 */
public final class Sha256Ids {
    private Sha256Ids() { }

    /** 计算字符串的 SHA-256 十六进制摘要。 */
    public static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("JVM 不支持 SHA-256", exception);
        }
    }

}
