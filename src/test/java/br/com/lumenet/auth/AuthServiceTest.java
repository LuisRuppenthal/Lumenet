package br.com.lumenet.auth;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private AppUserRepository appUserRepository;
    private PasswordEncoder passwordEncoder;
    private JwtTokenService jwtTokenService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        appUserRepository = mock(AppUserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtTokenService = mock(JwtTokenService.class);
        authService = new AuthService(appUserRepository, passwordEncoder, jwtTokenService);
    }

    @Test
    void authenticatesUserAndReturnsAccessTokenWithFifteenMinuteExpiry() {
        AppUser user = new AppUser("admin", "bcrypt-hash", AppUserRole.ADMIN);
        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret", "bcrypt-hash")).thenReturn(true);
        when(jwtTokenService.issueToken(user)).thenReturn("signed.jwt.token");

        LoginResponse response = authService.login(new LoginRequest("admin", "secret"));

        assertEquals("signed.jwt.token", response.accessToken());
        assertEquals(900, response.expiresInSeconds());
        verify(passwordEncoder).matches("secret", "bcrypt-hash");
        verify(jwtTokenService).issueToken(user);
    }

    @Test
    void rejectsUnknownUsernameWithoutIssuingToken() {
        when(appUserRepository.findByUsername("unknown")).thenReturn(Optional.empty());

        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("unknown", "secret"))
        );

        verifyNoInteractions(passwordEncoder, jwtTokenService);
    }

    @Test
    void rejectsIncorrectPasswordWithoutIssuingToken() {
        AppUser user = new AppUser("admin", "bcrypt-hash", AppUserRole.ADMIN);
        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);

        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("admin", "wrong"))
        );

        verify(passwordEncoder).matches("wrong", "bcrypt-hash");
        verifyNoInteractions(jwtTokenService);
    }
}
