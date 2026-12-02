package br.com.lumenet.auth;

public record LoginResponse(String accessToken, long expiresInSeconds) {
}
