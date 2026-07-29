package com.filemate.server.service.impl;

import com.filemate.server.domain.dto.Es256KeyPair;
import com.filemate.server.utils.KeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceImplTest {

    @TempDir
    Path tempDir;

    private Path privateKeyPath;
    private Path publicKeyPath;

    @BeforeEach
    void writeEs256PemFiles() throws Exception {
        Es256KeyPair pair = KeyGenerator.generateES256KeyPair();
        privateKeyPath = tempDir.resolve("jwt-private.pem");
        publicKeyPath = tempDir.resolve("jwt-public.pem");
        Files.writeString(privateKeyPath,
                toPem("PRIVATE KEY", pair.privateKey().getEncoded()));
        Files.writeString(publicKeyPath,
                toPem("PUBLIC KEY", pair.publicKey().getEncoded()));
    }

    @Test
    void signsAndVerifiesExpectedClaimsWithConfiguredKeys() throws Exception {
        JwtServiceImpl service = service("filemate-api");

        String token = service.generateAccessToken(
                "42", "ACCOUNT", List.of("conversation:read"));
        JWTClaimsSet claims = service.verifyAndParse(token);

        assertNotNull(claims);
        assertEquals("42", claims.getSubject());
        assertEquals("filemate-api", claims.getIssuer());
        assertEquals("ACCOUNT", claims.getStringClaim("principalType"));
        assertEquals(List.of("conversation:read"), claims.getStringListClaim("scope"));
        assertNotNull(claims.getJWTID());
    }

    @Test
    void rejectsTokenWhenIssuerDoesNotMatch() {
        String token = service("filemate-api").generateAccessToken(
                "42", "ACCOUNT", List.of("conversation:read"));

        assertNull(service("another-issuer").verifyAndParse(token));
    }

    @Test
    void requiresPrivateAndPublicPathsTogether() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> new JwtServiceImpl(
                        privateKeyPath.toString(), "", "filemate-api", 7200, 2592000));

        assertTrue(error.getMessage().contains("must be configured together"));
    }

    @Test
    void refreshTokensAreOpaqueAndUnique() {
        JwtServiceImpl service = service("filemate-api");

        String first = service.generateRefreshToken();
        String second = service.generateRefreshToken();

        assertNotEquals(first, second);
        assertTrue(first.length() >= 80);
        assertFalse(first.contains("="));
    }

    private JwtServiceImpl service(String issuer) {
        return new JwtServiceImpl(
                privateKeyPath.toString(),
                publicKeyPath.toString(),
                issuer,
                7200,
                2592000
        );
    }

    private static String toPem(String type, byte[] encoded) {
        String body = Base64.getMimeEncoder(64, System.lineSeparator().getBytes())
                .encodeToString(encoded);
        return "-----BEGIN " + type + "-----" + System.lineSeparator()
                + body + System.lineSeparator()
                + "-----END " + type + "-----" + System.lineSeparator();
    }
}
