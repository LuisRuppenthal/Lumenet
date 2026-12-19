package br.com.lumenet.agent.windows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;

public final class AgentLocalControlHarness {
    public static void main(String[] args) {
        Path directory = Path.of(args[0]);
        var protectedStore = new WindowsCredentialStore(directory);
        AgentChannelClient.Store store = new AgentChannelClient.Store() {
            @Override public byte[] load() throws java.io.IOException, InterruptedException {
                return Files.notExists(directory.resolve("credential.bin")) ? null : protectedStore.load();
            }
            @Override public void store(byte[] data) throws java.io.IOException, InterruptedException {
                AgentCommunicationConfiguration.persistCredential(directory, () -> {
                    protectedStore.store(data);
                    return null;
                });
            }
            @Override public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                    throws java.io.IOException, InterruptedException {
                return AgentCommunicationConfiguration.withCredentialLock(directory, operation);
            }
        };
        AgentChannelClient client = new AgentChannelClient(store, (path, data, secret) -> {
            boolean renewal = path.equals("/agent-channel/renew");
            if (!renewal && !path.equals("/agent-channel/pair")) throw new AssertionError("Caminho inesperado");
            if (renewal && !("B".repeat(43)).equals(secret)) throw new AssertionError("Credencial incorreta");
            String json = "{\"agentId\":\"00000000-0000-0000-0000-000000000002\","
                    + "\"siteId\":\"00000000-0000-0000-0000-000000000001\","
                    + "\"secret\":\"" + (renewal ? "C" : "B").repeat(43)
                    + "\",\"expiresAt\":\"2999-01-01T00:00:00Z\"}";
            return new AgentSecureTransport.Response(200, json.getBytes(StandardCharsets.UTF_8));
        }, Clock.systemUTC());
        AgentLocalControl.run(System.in, System.out, System.err, new WindowsAgentApplication.Communication(client, false));
    }

    private AgentLocalControlHarness() {
    }
}
