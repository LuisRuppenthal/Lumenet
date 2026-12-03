package br.com.lumenet.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
    private MutableClock clock;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        appUserRepository = mock(AppUserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode("lumenet-dummy-password"))
                .thenReturn("dummy-password-hash");
        jwtTokenService = mock(JwtTokenService.class);
        clock = new MutableClock(Instant.parse("2026-01-01T00:00:00Z"));
        authService = new AuthService(
                appUserRepository,
                passwordEncoder,
                jwtTokenService,
                clock
        );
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

        ArgumentCaptor<String> passwordHash = ArgumentCaptor.forClass(String.class);
        verify(passwordEncoder).matches(
                org.mockito.ArgumentMatchers.eq("secret"),
                passwordHash.capture()
        );
        assertEquals("dummy-password-hash", passwordHash.getValue());
        verifyNoInteractions(jwtTokenService);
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

    @Test
    void blocksLoginAfterFiveIncorrectAttemptsForFifteenMinutes() {
        AppUser user = new AppUser("admin", "bcrypt-hash", AppUserRole.ADMIN);
        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThrows(
                    InvalidCredentialsException.class,
                    () -> authService.login(new LoginRequest("admin", "wrong"))
            );
        }

        assertThrows(
                LoginRateLimitExceededException.class,
                () -> authService.login(new LoginRequest("admin", "wrong"))
        );
        verify(passwordEncoder, org.mockito.Mockito.times(5))
                .matches("wrong", "bcrypt-hash");
        verifyNoInteractions(jwtTokenService);

        clock.advance(Duration.ofMinutes(15));
        when(passwordEncoder.matches("secret", "bcrypt-hash")).thenReturn(true);
        when(jwtTokenService.issueToken(user)).thenReturn("signed.jwt.token");

        assertEquals(
                "signed.jwt.token",
                authService.login(new LoginRequest("admin", "secret")).accessToken()
        );
    }

    @Test
    void successfulLoginResetsFailedAttemptCount() {
        AppUser user = new AppUser("admin", "bcrypt-hash", AppUserRole.ADMIN);
        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);
        when(passwordEncoder.matches("secret", "bcrypt-hash")).thenReturn(true);
        when(jwtTokenService.issueToken(user)).thenReturn("signed.jwt.token");

        for (int attempt = 0; attempt < 4; attempt++) {
            assertThrows(
                    InvalidCredentialsException.class,
                    () -> authService.login(new LoginRequest("admin", "wrong"))
            );
        }
        authService.login(new LoginRequest("admin", "secret"));

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThrows(
                    InvalidCredentialsException.class,
                    () -> authService.login(new LoginRequest("admin", "wrong"))
            );
        }
    }

    @Test
    void failuresOlderThanFifteenMinutesDoNotCountTowardTheLimit() {
        AppUser user = new AppUser("admin", "bcrypt-hash", AppUserRole.ADMIN);
        when(appUserRepository.findByUsername("admin")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "bcrypt-hash")).thenReturn(false);

        for (int attempt = 0; attempt < 4; attempt++) {
            assertThrows(
                    InvalidCredentialsException.class,
                    () -> authService.login(new LoginRequest("admin", "wrong"))
            );
        }

        clock.advance(Duration.ofMinutes(15));
        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("admin", "wrong"))
        );
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThrows(
                    InvalidCredentialsException.class,
                    () -> authService.login(new LoginRequest("admin", "wrong"))
            );
        }
        assertThrows(
                InvalidCredentialsException.class,
                () -> authService.login(new LoginRequest("admin", "wrong"))
        );
        assertThrows(
                LoginRateLimitExceededException.class,
                () -> authService.login(new LoginRequest("admin", "wrong"))
        );
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        private void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant, zone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
