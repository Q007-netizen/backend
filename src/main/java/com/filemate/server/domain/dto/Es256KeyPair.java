package com.filemate.server.domain.dto;

import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;

/**
 * ES256 密钥对值对象。
 */
public record Es256KeyPair(ECPrivateKey privateKey, ECPublicKey publicKey) {}
