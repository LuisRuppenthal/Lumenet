package br.com.lumenet.auth;

import java.util.Objects;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerIntegrationTest {

    @NonNull
    private static final MediaType JSON_MEDIA_TYPE =
            Objects.requireNonNull(MediaType.APPLICATION_JSON);

    private static final String TEST_SECRET =
            "test-secret-with-at-least-32-bytes-long";

    private final AppUserRepository appUserRepository = mock(AppUserRepository.class);
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JwtTokenService jwtTokenService = new JwtTokenService(
                new ObjectMapper(),
                TEST_SECRET
        );
        AuthService authService = new AuthService(
                appUserRepository,
                passwordEncoder,
                jwtTokenService
        );
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService))
                .build();

        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(
                new AppUser("admin", passwordEncoder.encode("admin-secret"), AppUserRole.ADMIN)
        ));
    }

    @Test
    void loginWithCorrectCredentialsReturnsSignedToken() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {"username":"admin","password":"admin-secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.accessToken").value(Objects.requireNonNull(
                        Matchers.matchesPattern(
                                "^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+$"
                        )
                )))
                .andExpect(jsonPath("$.expiresInSeconds").value(900));
    }

    @Test
    void loginWithIncorrectCredentialsReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {"username":"admin","password":"wrong"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Usuário ou senha inválidos"));
    }

    @Test
    void sixthIncorrectLoginAttemptReturnsTooManyRequests() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(JSON_MEDIA_TYPE)
                            .content("""
                                    {"username":"admin","password":"wrong"}
                                    """))
                    .andExpect(status().isUnauthorized());
        }

        mockMvc.perform(post("/api/auth/login")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {"username":"admin","password":"wrong"}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(
                        "Muitas tentativas de login. Tente novamente em 15 minutos"
                ));
    }
}
