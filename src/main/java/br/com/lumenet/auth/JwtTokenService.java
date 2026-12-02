package br.com.lumenet.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
public class JwtTokenService {

    public static final long EXPIRATION_SECONDS = 15 * 60;

    private static final String SIGNATURE_ALGORITHM = "HmacSHA256";
    private static final String JWT_HEADER = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";

    private final ObjectMapper objectMapper;
    private final String jwtSecret;

    public JwtTokenService(
            ObjectMapper objectMapper,
            @Value("${lumenet.auth.jwt-secret:}") String jwtSecret
    ) {
        this.objectMapper = objectMapper;
        this.jwtSecret = jwtSecret;
    }

    public String issueToken(AppUser user) {
        byte[] key = jwtSecret.getBytes(StandardCharsets.UTF_8);
        if (key.length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET deve conter pelo menos 32 bytes para assinar tokens"
            );
        }

        Instant issuedAt = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", user.getUsername());
        claims.put("role", user.getRole().name());
        claims.put("iat", issuedAt.getEpochSecond());
        claims.put("exp", issuedAt.plusSeconds(EXPIRATION_SECONDS).getEpochSecond());

        String header = encode(JWT_HEADER.getBytes(StandardCharsets.UTF_8));
        String payload = encode(writeClaims(claims));
        String signingInput = header + "." + payload;
        return signingInput + "." + encode(sign(signingInput, key));
    }

    private byte[] writeClaims(Map<String, Object> claims) {
        try {
            return objectMapper.writeValueAsBytes(claims);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Não foi possível gerar o token de acesso", exception);
        }
    }

    private byte[] sign(String signingInput, byte[] key) {
        try {
            Mac mac = Mac.getInstance(SIGNATURE_ALGORITHM);
            mac.init(new SecretKeySpec(key, SIGNATURE_ALGORITHM));
            return mac.doFinal(signingInput.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Não foi possível assinar o token de acesso", exception);
        }
    }

    private String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
