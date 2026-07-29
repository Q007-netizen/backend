package com.filemate.server.utils;

import com.filemate.server.domain.dto.Es256KeyPair;

import java.security.*;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;

/**
 * ES256 密钥对生成工具。
 * 仅在开发模式下（未配置 JWT key 路径时）使用内存密钥。
 */
public final class KeyGenerator {

    private KeyGenerator() {
    }

    /**
     * 生成 ES256 (P-256) 密钥对。
     */
    public static Es256KeyPair generateES256KeyPair() {
        try {
            KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
            gen.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
            KeyPair pair = gen.generateKeyPair();
            return new Es256KeyPair(
                    (ECPrivateKey) pair.getPrivate(),
                    (ECPublicKey) pair.getPublic()
            );
        } catch (Exception e) {
            throw new RuntimeException("Failed to generate ES256 key pair", e);
        }
    }
}
