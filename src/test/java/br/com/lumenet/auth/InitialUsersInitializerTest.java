package br.com.lumenet.auth;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("null")
class InitialUsersInitializerTest {

    private AppUserRepository appUserRepository;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        appUserRepository = mock(AppUserRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();
    }

    @Test
    void createsConfiguredUsersWithBcryptPasswordHashes() {
        when(appUserRepository.existsByUsername("admin")).thenReturn(false);
        when(appUserRepository.existsByUsername("reader")).thenReturn(false);
        InitialUsersInitializer initializer = initializer(List.of(
                new InitialUsersProperties.InitialUser("admin", "admin-secret", AppUserRole.ADMIN),
                new InitialUsersProperties.InitialUser("reader", "reader-secret", AppUserRole.READER)
        ));

        initializer.initializeConfiguredUsers();

        ArgumentCaptor<AppUser> users = ArgumentCaptor.forClass(AppUser.class);
        verify(appUserRepository, times(2)).save(users.capture());
        List<AppUser> savedUsers = users.getAllValues();

        assertEquals("admin", savedUsers.get(0).getUsername());
        assertEquals(AppUserRole.ADMIN, savedUsers.get(0).getRole());
        assertNotEquals("admin-secret", savedUsers.get(0).getPasswordHash());
        assertTrue(passwordEncoder.matches("admin-secret", savedUsers.get(0).getPasswordHash()));

        assertEquals("reader", savedUsers.get(1).getUsername());
        assertEquals(AppUserRole.READER, savedUsers.get(1).getRole());
        assertNotEquals("reader-secret", savedUsers.get(1).getPasswordHash());
        assertTrue(passwordEncoder.matches("reader-secret", savedUsers.get(1).getPasswordHash()));
    }

    @Test
    void skipsUsersWhenBothConfigurationValuesAreBlank() {
        InitialUsersInitializer initializer = initializer(List.of(
                new InitialUsersProperties.InitialUser("", "", AppUserRole.ADMIN)
        ));

        initializer.initializeConfiguredUsers();

        verify(appUserRepository, never()).save(any(AppUser.class));
    }

    @Test
    void rejectsPartiallyConfiguredInitialUser() {
        InitialUsersInitializer initializer = initializer(List.of(
                new InitialUsersProperties.InitialUser("admin", "", AppUserRole.ADMIN)
        ));

        assertThrows(IllegalStateException.class, initializer::initializeConfiguredUsers);
    }

    @Test
    void doesNotOverwriteAnExistingConfiguredUser() {
        when(appUserRepository.existsByUsername("admin")).thenReturn(true);
        InitialUsersInitializer initializer = initializer(List.of(
                new InitialUsersProperties.InitialUser("admin", "new-secret", AppUserRole.ADMIN)
        ));

        initializer.initializeConfiguredUsers();

        verify(appUserRepository, never()).save(any(AppUser.class));
    }

    private InitialUsersInitializer initializer(List<InitialUsersProperties.InitialUser> users) {
        return new InitialUsersInitializer(
                appUserRepository,
                passwordEncoder,
                new InitialUsersProperties(users)
        );
    }
}
