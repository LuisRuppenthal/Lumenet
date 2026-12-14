package br.com.lumenet.check;

public enum CheckReason {
    LEGACY("Resultado anterior sem identidade confirmada"),
    NO_REGISTERED_MAC("Nenhum MAC cadastrado para confirmar a identidade"),
    EVIDENCE_UNAVAILABLE("Evidência atual de identidade indisponível"),
    EVIDENCE_EXPIRED("Evidência de identidade expirada"),
    MAC_MISMATCH("O MAC observado difere dos MACs cadastrados"),
    TARGET_REJECTED("O alvo não pôde ser verificado"),
    PROTOCOL_FAILURE("Falha na verificação do protocolo com identidade confirmada"),
    IDENTITY_CONFIRMED("Identidade confirmada por evidência local atual");

    private final String description;

    CheckReason(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
