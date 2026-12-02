package br.com.lumenet.auth;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = "O usuário é obrigatório") String username,
        @NotBlank(message = "A senha é obrigatória") String password
) {
}
