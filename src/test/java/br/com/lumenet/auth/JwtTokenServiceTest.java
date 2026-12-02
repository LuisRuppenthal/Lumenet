package br.com.lumenet.auth;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenServiceTest {

    private static final String TEST_SECRET =
            "test-secret-with-at-least-32-bytes-long";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void issuesSignedJwtWithIdentityRoleAndFifteenMinuteExpiry() throws Exception {
        JwtTokenService tokenService = new JwtTokenService(objectMapper, TEST_SECRET);
        String token = tokenService.issueToken(
                new AppUser("reader", "bcrypt-hash", AppUserRole.READER)
        );
        String[] parts = token.split("\\.");

        assertEquals(3, parts.length);
        assertEquals(
                Map.of("alg", "HS256", "typ", "JWT"),
                objectMapper.readValue(decode(parts[0]), Map.class)
        );
        Map<String, Object> claims = objectMapper.readValue(
                decode(parts[1]),
                new TypeReference<>() {
                }
        );
        assertEquals("reader", claims.get("sub"));
        assertEquals("READER", claims.get("role"));
        assertEquals(
                ((Number) claims.get("iat")).longValue() + 900,
                ((Number) claims.get("exp")).longValue()
        );

        String signingInput = parts[0] + "." + parts[1];
        String expectedSignature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(signForTest(signingInput));
        assertEquals(expectedSignature, parts[2]);
    }

    @Test
    void rejectsMissingOrShortSigningSecret() {
        JwtTokenService tokenService = new JwtTokenService(objectMapper, "short");

        assertThrows(
                IllegalStateException.class,
                () -> tokenService.issueToken(
                        new AppUser("reader", "bcrypt-hash", AppUserRole.READER)
                )
        );
    }

    @Test
    void rejectsExpiredToken() throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8)
        );
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                objectMapper.writeValueAsBytes(Map.of(
                        "sub", "reader",
                        "role", "READER",
                        "exp", Instant.now().getEpochSecond() - 1
                ))
        );
        String signingInput = header + "." + payload;
        String token = signingInput + "."
                + Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(signForTest(signingInput));

        assertTrue(new JwtTokenService(objectMapper, TEST_SECRET)
                .verifyToken(token)
                .isEmpty());
    }

    private byte[] decode(String value) {
        return Base64.getUrlDecoder().decode(value);
    }

    private byte[] signForTest(String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(
                TEST_SECRET.getBytes(StandardCharsets.UTF_8),
                "HmacSHA256"
        ));
        return mac.doFinal(value.getBytes(StandardCharsets.US_ASCII));
    }
}
