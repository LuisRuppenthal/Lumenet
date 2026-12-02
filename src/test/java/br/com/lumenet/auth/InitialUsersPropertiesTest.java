package br.com.lumenet.auth;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InitialUsersPropertiesTest {

    @Test
    void bindsInitialUsersFromApplicationConfiguration() {
        MapConfigurationPropertySource source = new MapConfigurationPropertySource(Map.of(
                "lumenet.auth.users[0].username", "admin-from-env",
                "lumenet.auth.users[0].password", "admin-secret",
                "lumenet.auth.users[0].role", "ADMIN",
                "lumenet.auth.users[1].username", "reader-from-env",
                "lumenet.auth.users[1].password", "reader-secret",
                "lumenet.auth.users[1].role", "READER"
        ));

        InitialUsersProperties properties = new Binder(source)
                .bind("lumenet.auth", InitialUsersProperties.class)
                .orElseThrow(() -> new AssertionError("Configuração não foi vinculada"));

        assertEquals("admin-from-env", properties.users().get(0).username());
        assertEquals(AppUserRole.ADMIN, properties.users().get(0).role());
        assertEquals("reader-from-env", properties.users().get(1).username());
        assertEquals(AppUserRole.READER, properties.users().get(1).role());
    }
}
