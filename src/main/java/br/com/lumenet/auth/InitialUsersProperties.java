package br.com.lumenet.auth;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "lumenet.auth")
public record InitialUsersProperties(List<InitialUser> users) {

    public InitialUsersProperties {
        users = users == null ? List.of() : List.copyOf(users);
    }

    public record InitialUser(String username, String password, AppUserRole role) {
    }
}
