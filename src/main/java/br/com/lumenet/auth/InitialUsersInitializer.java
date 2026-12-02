package br.com.lumenet.auth;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class InitialUsersInitializer implements ApplicationRunner {

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final InitialUsersProperties initialUsersProperties;

    public InitialUsersInitializer(
            AppUserRepository appUserRepository,
            PasswordEncoder passwordEncoder,
            InitialUsersProperties initialUsersProperties
    ) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.initialUsersProperties = initialUsersProperties;
    }

    @Override
    public void run(ApplicationArguments args) {
        initializeConfiguredUsers();
    }

    void initializeConfiguredUsers() {
        for (InitialUsersProperties.InitialUser initialUser : initialUsersProperties.users()) {
            initializeUser(initialUser);
        }
    }

    private void initializeUser(InitialUsersProperties.InitialUser initialUser) {
        boolean hasUsername = initialUser.username() != null && !initialUser.username().isBlank();
        boolean hasPassword = initialUser.password() != null && !initialUser.password().isBlank();

        if (!hasUsername && !hasPassword) {
            return;
        }
        if (!hasUsername || !hasPassword || initialUser.role() == null) {
            throw new IllegalStateException(
                    "Configuração incompleta para um usuário inicial do Lumenet"
            );
        }
        if (!appUserRepository.existsByUsername(initialUser.username())) {
            appUserRepository.save(new AppUser(
                    initialUser.username(),
                    passwordEncoder.encode(initialUser.password()),
                    initialUser.role()
            ));
        }
    }
}
