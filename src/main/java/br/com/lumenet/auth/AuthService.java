package br.com.lumenet.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final Duration ATTEMPT_WINDOW = Duration.ofMinutes(15);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;
    private final JwtTokenService jwtTokenService;
    private final Clock clock;
    private final ConcurrentHashMap<String, LoginAttemptState> loginAttempts =
            new ConcurrentHashMap<>();

    @Autowired
    public AuthService(
            AppUserRepository appUserRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService
    ) {
        this(appUserRepository, passwordEncoder, jwtTokenService, Clock.systemUTC());
    }

    AuthService(
            AppUserRepository appUserRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            Clock clock
    ) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("lumenet-dummy-password");
        this.jwtTokenService = jwtTokenService;
        this.clock = clock;
    }

    public LoginResponse login(LoginRequest request) {
        String username = request.username();
        LoginAttemptState state = loginAttempts.computeIfAbsent(
                username,
                ignored -> new LoginAttemptState()
        );
        synchronized (state) {
            Instant now = clock.instant();
            if (state.blockedUntil != null) {
                if (now.isBefore(state.blockedUntil)) {
                    throw new LoginRateLimitExceededException();
                }
                state.failedAttempts.clear();
                state.blockedUntil = null;
            }

            Instant windowStart = now.minus(ATTEMPT_WINDOW);
            while (!state.failedAttempts.isEmpty()
                    && !state.failedAttempts.peekFirst().isAfter(windowStart)) {
                state.failedAttempts.removeFirst();
            }

            AppUser user = appUserRepository.findByUsername(username).orElse(null);
            String passwordHash = user == null
                    ? dummyPasswordHash
                    : user.getPasswordHash();
            boolean passwordMatches = passwordEncoder.matches(request.password(), passwordHash);
            if (user == null || !passwordMatches) {
                state.failedAttempts.addLast(now);
                if (state.failedAttempts.size() >= MAX_FAILED_ATTEMPTS) {
                    state.blockedUntil = now.plus(ATTEMPT_WINDOW);
                }
                throw new InvalidCredentialsException();
            }

            state.failedAttempts.clear();
            return new LoginResponse(
                    jwtTokenService.issueToken(user),
                    JwtTokenService.EXPIRATION_SECONDS
            );
        }
    }

    private static final class LoginAttemptState {

        private final Deque<Instant> failedAttempts = new ArrayDeque<>();
        private Instant blockedUntil;
    }
}
