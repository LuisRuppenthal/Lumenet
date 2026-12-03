package br.com.lumenet.auth;

public class LoginRateLimitExceededException extends RuntimeException {

    public LoginRateLimitExceededException() {
        super("Muitas tentativas de login. Tente novamente em 15 minutos");
    }
}
