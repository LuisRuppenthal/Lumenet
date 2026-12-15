package br.com.lumenet.agent;

final class AgentValidationException extends AgentSecurityException {
    AgentValidationException() {
        super("Inventário do agente inválido");
    }
}
