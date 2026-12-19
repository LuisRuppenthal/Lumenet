package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Properties;
import java.util.Set;

import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;

final class AgentCommunicationConfiguration {
    private static final Set<String> KEYS = Set.of("server", "credentialDirectory", "commandPolling", "scanPolling");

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
        String scans = properties.getProperty("scanPolling", "false");
        if (!scans.equals("true") && !scans.equals("false")) {
            throw new IOException("Configuração de buscas inválida");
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
                    persistCredential(directory, () -> {
                        protectedStore.store(data);
                        return null;
                    });
                }

                @Override
                public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                        throws IOException, InterruptedException {
                    return withCredentialLock(directory, operation);
                }
            };
            AgentChannelClient client = new AgentChannelClient(URI.create(properties.getProperty("server")), store);
            return new WindowsAgentApplication.Communication(client, Boolean.parseBoolean(polling),
                    Boolean.parseBoolean(scans));
        } catch (IllegalArgumentException exception) {
            throw new IOException("Configuração de comunicação inválida", exception);
        }
    }

    static <T> T withCredentialLock(Path directory, AgentChannelClient.LockedOperation<T> operation)
            throws IOException, InterruptedException {
        try (FileChannel channel = FileChannel.open(directory.resolve("credential.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            try (FileLock lock = channel.tryLock()) {
                if (lock == null) {
                    throw new IOException("Credencial protegida em uso por outro processo");
                }
                if (!Files.notExists(directory.resolve("credential.pending"), LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Gravação anterior de credencial inconclusiva; vínculo suspenso");
                }
                return operation.run();
            } catch (OverlappingFileLockException exception) {
                throw new IOException("Credencial protegida em uso por outra operação", exception);
            }
        }
    }

    static void persistCredential(Path directory, AgentChannelClient.LockedOperation<Void> write)
            throws IOException, InterruptedException {
        Path pending = directory.resolve("credential.pending");
        try (FileChannel marker = FileChannel.open(pending,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
            marker.force(true);
        }
        write.run();
        Files.delete(pending);
    }
}
