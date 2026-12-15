package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Properties;
import java.util.Set;

import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;

final class AgentCommunicationConfiguration {
    private static final Set<String> KEYS = Set.of("server", "credentialDirectory", "commandPolling");

    private AgentCommunicationConfiguration() {
    }

    static WindowsAgentApplication.Communication load(Path file) throws IOException {
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > 4096) {
            throw new IOException("Arquivo de configuração do agente inválido");
        }
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            properties.load(input);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Arquivo de configuração do agente inválido", exception);
        }
        if (!KEYS.containsAll(properties.stringPropertyNames())
                || properties.getProperty("server") == null
                || properties.getProperty("credentialDirectory") == null) {
            throw new IOException("Configuração de comunicação incompleta ou desconhecida");
        }
        String polling = properties.getProperty("commandPolling", "false");
        if (!polling.equals("true") && !polling.equals("false")) {
            throw new IOException("Configuração de comandos inválida");
        }
        try {
            Path directory = Path.of(properties.getProperty("credentialDirectory"));
            if (!directory.isAbsolute()) {
                throw new IllegalArgumentException("Diretório relativo");
            }
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Diretório de credenciais indisponível");
            }
            WindowsCredentialStore protectedStore = new WindowsCredentialStore(directory);
            AgentChannelClient.Store store = new AgentChannelClient.Store() {
                @Override
                public byte[] load() throws IOException, InterruptedException {
                    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Diretório de credenciais indisponível");
                    }
                    if (Files.notExists(directory.resolve("credential.bin"), LinkOption.NOFOLLOW_LINKS)) {
                        return null;
                    }
                    return protectedStore.load();
                }

                @Override
                public void store(byte[] data) throws IOException, InterruptedException {
                    protectedStore.store(data);
                }
            };
            AgentChannelClient client = new AgentChannelClient(URI.create(properties.getProperty("server")), store);
            return new WindowsAgentApplication.Communication(client, Boolean.parseBoolean(polling));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Configuração de comunicação inválida", exception);
        }
    }
}
