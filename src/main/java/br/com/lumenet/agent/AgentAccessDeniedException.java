package br.com.lumenet.agent;

final class AgentAccessDeniedException extends RuntimeException {
    AgentAccessDeniedException(String message) {
        super(message);
    }
}
