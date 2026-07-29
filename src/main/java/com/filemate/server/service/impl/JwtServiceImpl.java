package com.filemate.server.service.impl;

import com.filemate.server.service.IJwtService;
import com.filemate.server.utils.KeyGenerator;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * JWT 服务：ES256 签发、验证、解析。
 * 私钥签名，公钥验证。
 */
@Component
public class JwtServiceImpl implements IJwtService {

    private static final Logger log = LoggerFactory.getLogger(JwtServiceImpl.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final ECPrivateKey privateKey;
    private final ECPublicKey publicKey;
    private final String issuer;
    private final long accessTokenTtlSeconds;
    private final long refreshTokenTtlSeconds;

    public JwtServiceImpl(
            @Value("${filemate.jwt.private-key-path:}") String privateKeyPath,
            @Value("${filemate.jwt.public-key-path:}") String publicKeyPath,
            @Value("${filemate.jwt.issuer}") String issuer,
            @Value("${filemate.jwt.access-token-ttl:7200}") long accessTokenTtlSeconds,
            @Value("${filemate.jwt.refresh-token-ttl:2592000}") long refreshTokenTtlSeconds
    ) {
        this.issuer = issuer;
        this.accessTokenTtlSeconds = accessTokenTtlSeconds;
        this.refreshTokenTtlSeconds = refreshTokenTtlSeconds;

        boolean hasPrivateKeyPath = privateKeyPath != null && !privateKeyPath.isBlank();
        boolean hasPublicKeyPath = publicKeyPath != null && !publicKeyPath.isBlank();
        if (hasPrivateKeyPath != hasPublicKeyPath) {
            throw new IllegalStateException(
                    "JWT_PRIVATE_KEY_PATH and JWT_PUBLIC_KEY_PATH must be configured together");
        }

        if (hasPrivateKeyPath) {
            this.privateKey = loadPrivateKey(privateKeyPath);
            this.publicKey = loadPublicKey(publicKeyPath);
            log.info("JWT keys loaded from files. Algorithm: ES256");
        } else {
            log.warn("JWT key paths not set — generating in-memory keys (dev only)");
            var pair = KeyGenerator.generateES256KeyPair();
            this.privateKey = pair.privateKey();
            this.publicKey = pair.publicKey();
        }
    }

    // ===== 签发 =====

    @Override
    public String generateAccessToken(String subject, String principalType, List<String> scopes) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(subject)
                .claim("principalType", principalType)
                .claim("scope", scopes)
                .jwtID(UUID.randomUUID().toString())
                .issuer(issuer)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(accessTokenTtlSeconds)))
                .build();
        return sign(claims);
    }

    @Override
    public String generateRefreshToken() {
        byte[] randomBytes = new byte[64];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    @Override
    public long getAccessTokenTtlSeconds() {
        return accessTokenTtlSeconds;
    }

    @Override
    public long getRefreshTokenTtlSeconds() {
        return refreshTokenTtlSeconds;
    }

    // ===== 验证 =====

    @Override
    public JWTClaimsSet verifyAndParse(String token) {
        try {
            SignedJWT signedJWT = SignedJWT.parse(token);

            if (!JWSAlgorithm.ES256.equals(signedJWT.getHeader().getAlgorithm())) {
                log.warn("JWT algorithm rejected: {}", signedJWT.getHeader().getAlgorithm());
                return null;
            }

            JWSVerifier verifier = new ECDSAVerifier(publicKey);
            if (!signedJWT.verify(verifier)) {
                log.warn("JWT signature verification failed");
                return null;
            }

            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();

            if (!issuer.equals(claims.getIssuer())) {
                log.warn("JWT issuer rejected");
                return null;
            }

            // 检查过期时间和生效时间
            Instant now = Instant.now();
            if (claims.getExpirationTime() == null
                    || claims.getExpirationTime().toInstant().isBefore(now)) {
                log.debug("JWT expired: sub={}", claims.getSubject());
                return null;
            }
            if (claims.getNotBeforeTime() != null
                    && claims.getNotBeforeTime().toInstant().isAfter(now)) {
                log.debug("JWT is not valid yet: sub={}", claims.getSubject());
                return null;
            }

            return claims;
        } catch (ParseException | JOSEException e) {
            log.warn("JWT verification failed: {}", e.getMessage());
            return null;
        }
    }

    // ===== 内部方法 =====

    private String sign(JWTClaimsSet claims) {
        try {
            JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.ES256).build();
            SignedJWT signedJWT = new SignedJWT(header, claims);
            JWSSigner signer = new ECDSASigner(privateKey);
            signedJWT.sign(signer);
            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new RuntimeException("Failed to sign JWT", e);
        }
    }

    private ECPrivateKey loadPrivateKey(String path) {
        try {
            String pem = Files.readString(Path.of(path));
            String base64 = pem
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s", "");
            byte[] keyBytes = Base64.getDecoder().decode(base64);
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance("EC");
            return (ECPrivateKey) keyFactory.generatePrivate(spec);
        } catch (Exception e) {
            throw new RuntimeException(
                    "Failed to load PKCS#8 JWT private key from: " + path, e);
        }
    }

    private ECPublicKey loadPublicKey(String path) {
        try {
            String pem = Files.readString(Path.of(path));
            String base64 = pem
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s", "");
            byte[] keyBytes = Base64.getDecoder().decode(base64);
            X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
            KeyFactory keyFactory = KeyFactory.getInstance("EC");
            return (ECPublicKey) keyFactory.generatePublic(spec);
        } catch (Exception e) {
            throw new RuntimeException("Failed to load JWT public key from: " + path, e);
        }
    }
}
