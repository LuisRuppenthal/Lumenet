package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentCommunicationConfigurationTest {
    @TempDir Path directory;

    @Test
    void acceptsOnlyExplicitHttpsAndExistingAbsoluteCredentialDirectory() throws Exception {
        Path config = directory.resolve("agent.properties");
        assertNull(AgentCommunicationConfiguration.load(config));
        String path = directory.toAbsolutePath().toString().replace("\\", "\\\\");
        Files.writeString(config, "server=https://localhost:8443\ncredentialDirectory=" + path + "\n");
        var configuration = AgentCommunicationConfiguration.load(config);
        assertFalse(configuration.pollCommands());
        assertFalse(configuration.pollScans());
        assertFalse(configuration.client().report(() -> { throw new AssertionError("agente não pareado"); }));

        Files.writeString(config, "server=http://localhost\ncredentialDirectory=" + path + "\n");
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.load(config));
        Files.writeString(config, "server=https://localhost\ncredentialDirectory=" + path + "\nunknown=value\n");
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.load(config));
        Files.writeString(config, "server=https://localhost\ncredentialDirectory=" + path + "\ncommandPolling=sim\n");
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.load(config));
        Files.writeString(config, "server=https://localhost\ncredentialDirectory=" + path + "\nscanPolling=sim\n");
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.load(config));
        Files.writeString(config, "server=https://localhost\ncredentialDirectory=" + path + "\nscanPolling=true\n");
        assertTrue(AgentCommunicationConfiguration.load(config).pollScans());
        Files.writeString(config, "server=https://localhost\ncredentialDirectory=relative\n");
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.load(config));
    }

    @Test
    void preventsConcurrentCredentialUpdates() throws Exception {
        AgentCommunicationConfiguration.withCredentialLock(directory, () -> {
            assertThrows(IOException.class, () -> AgentCommunicationConfiguration.withCredentialLock(
                    directory, () -> null));
            return null;
        });
        AgentCommunicationConfiguration.withCredentialLock(directory, () -> null);
    }

    @Test
    void blocksFurtherOperationsAfterAnUncertainWrite() throws Exception {
        AgentCommunicationConfiguration.withCredentialLock(directory, () -> {
            assertThrows(IOException.class, () -> AgentCommunicationConfiguration.persistCredential(directory, () -> {
                throw new IOException("Resultado desconhecido");
            }));
            return null;
        });
        assertTrue(Files.exists(directory.resolve("credential.pending")));
        assertThrows(IOException.class, () -> AgentCommunicationConfiguration.withCredentialLock(
                directory, () -> null));
    }

    @Test
    void doesNotReportInventoryDuringOrAfterAnUncertainCredentialWrite() throws Exception {
        Path config = directory.resolve("agent.properties");
        String path = directory.toAbsolutePath().toString().replace("\\", "\\\\");
        Files.writeString(config, "server=https://localhost:8443\ncredentialDirectory=" + path + "\n");
        var client = AgentCommunicationConfiguration.load(config).client();
        AgentChannelClient.Inventory inventory = () -> {
            throw new AssertionError("Inventário não deveria ser consultado");
        };

        AgentCommunicationConfiguration.withCredentialLock(directory, () -> {
            assertThrows(IOException.class, () -> client.report(inventory));
            return null;
        });
        Files.createFile(directory.resolve("credential.pending"));
        assertThrows(IOException.class, () -> client.report(inventory));
    }
}
