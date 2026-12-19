package br.com.lumenet.agent.windows;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;

public final class WindowsAgentPackageProbe {
    public static void main(String[] args) throws Exception {
        var configuration = AgentCommunicationConfiguration.load(Path.of(args[0]));
        if (configuration == null || configuration.pollCommands()
                || configuration.client().report(() -> new WindowsAgentStatus.Report(Instant.now(),
                        WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, List.of()))) {
            throw new IllegalStateException("Estado de pareamento inesperado");
        }
        try (var resource = WindowsCredentialStore.class.getResourceAsStream("/agent/credential/store.ps1")) {
            if (resource == null) {
                throw new IllegalStateException("Recurso DPAPI ausente");
            }
        }
        System.out.println("Comunicação e recurso DPAPI disponíveis no pacote.");
    }

    private WindowsAgentPackageProbe() {
    }
}
