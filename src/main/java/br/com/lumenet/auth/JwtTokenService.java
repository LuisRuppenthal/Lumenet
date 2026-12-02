package br.com.lumenet.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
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
        if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET deve conter pelo menos 32 bytes para assinar tokens"
            );
        }
        this.objectMapper = objectMapper;
        this.jwtSecret = jwtSecret;
    }

    public String issueToken(AppUser user) {
        byte[] key = jwtSecret.getBytes(StandardCharsets.UTF_8);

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

    public Optional<TokenIdentity> verifyToken(String token) {
        if (token == null || token.length() > 8192) {
            return Optional.empty();
        }

        String[] parts = token.split("\\.", -1);
        byte[] key = jwtSecret.getBytes(StandardCharsets.UTF_8);
        if (parts.length != 3 || key.length < 32) {
            return Optional.empty();
        }

        byte[] providedSignature;
        try {
            providedSignature = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }

        String signingInput = parts[0] + "." + parts[1];
        if (!MessageDigest.isEqual(sign(signingInput, key), providedSignature)) {
            return Optional.empty();
        }

        JsonNode header;
        JsonNode claims;
        try {
            header = objectMapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
            claims = objectMapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
        } catch (IllegalArgumentException | IOException exception) {
            return Optional.empty();
        }

        if (header == null || !header.isObject()
                || !header.path("alg").isTextual()
                || !"HS256".equals(header.path("alg").textValue())
                || !header.path("typ").isTextual()
                || !"JWT".equals(header.path("typ").textValue())
                || claims == null || !claims.isObject()) {
            return Optional.empty();
        }

        JsonNode subject = claims.path("sub");
        JsonNode roleClaim = claims.path("role");
        JsonNode expiration = claims.path("exp");
        if (!subject.isTextual() || subject.textValue().isBlank()
                || !roleClaim.isTextual()
                || !expiration.isIntegralNumber() || !expiration.canConvertToLong()
                || expiration.longValue() <= Instant.now().getEpochSecond()) {
            return Optional.empty();
        }

        try {
            AppUserRole role = AppUserRole.valueOf(roleClaim.textValue());
            return Optional.of(new TokenIdentity(subject.textValue(), role));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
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

    public record TokenIdentity(String username, AppUserRole role) {
    }
}
