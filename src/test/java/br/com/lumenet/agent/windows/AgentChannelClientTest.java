package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.EnumSet;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.agent.AgentEvidenceEnvelope;
import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;
import br.com.lumenet.agent.windows.scan.WindowsScanExecutor;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentChannelClientTest {
    private static final UUID AGENT = UUID.randomUUID();
    private static final UUID SITE = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID COMMAND = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final String SECRET = "A".repeat(43);
    private static final String NEXT_SECRET = "B".repeat(43);
    private static final String CODE = "C".repeat(43);
    private static final ObjectMapper JSON = new ObjectMapper();
    private final MemoryStore store = new MemoryStore();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void pairsStoresAndReportsAnInventoryUsingTheAuthenticatedChallenge() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        var client = client((path, data, secret) -> {
            var body = JSON.readTree(data);
            return switch (calls.incrementAndGet()) {
                case 1 -> {
                    assertEquals("/agent-channel/pair", path);
                    assertEquals(CODE, body.get("code").asText());
                    assertEquals(null, secret);
                    yield ok(binding(AGENT, SITE, SECRET));
                }
                case 2 -> {
                    assertEquals("/agent-channel/status/challenge", path);
                    assertEquals(SECRET, secret);
                    assertEquals(AGENT.toString(), body.get("agentId").asText());
                    yield ok(challenge(AGENT, SITE));
                }
                case 3 -> {
                    assertEquals("/agent-channel/status/inventory", path);
                    assertEquals(SECRET, secret);
                    assertEquals(CHALLENGE.toString(), body.get("challengeId").asText());
                    assertEquals("NO_IPV4_CANDIDATE", body.get("report").get("networkState").asText());
                    yield empty();
                }
                default -> throw new AssertionError("Requisição inesperada");
            };
        });
        assertFalse(client.report(AgentChannelClientTest::inventory));
        client.pair(CODE);
        assertTrue(client.report(AgentChannelClientTest::inventory));
        assertEquals(3, calls.get());
        assertFalse(new String(store.lastInput, StandardCharsets.UTF_8).contains(SECRET));
    }

    @Test
    void renewalRequiresOldCredentialAndDoesNotSaveMismatchedIdentity() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        byte[] before = store.data.clone();
        var client = client((path, data, secret) -> {
            assertEquals("/agent-channel/renew", path);
            assertEquals(SECRET, secret);
            assertEquals(CODE, JSON.readTree(data).get("code").asText());
            return ok(binding(UUID.randomUUID(), SITE, NEXT_SECRET));
        });
        assertThrows(IOException.class, () -> client.renew(CODE));
        assertArrayEquals(before, store.data);

        var good = client((path, data, secret) -> ok(binding(AGENT, SITE, NEXT_SECRET)));
        good.renew(CODE);
        assertEquals(NEXT_SECRET, JSON.readTree(store.data).get("secret").asText());
    }

    @Test
    void rejectsWrongExpiredOrMalformedChallengesBeforeTakingInventory() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        AtomicInteger inventories = new AtomicInteger();
        var wrong = client((path, data, secret) -> ok(challenge(UUID.randomUUID(), SITE)));
        assertThrows(IOException.class, () -> wrong.report(() -> {
            inventories.incrementAndGet();
            return inventory();
        }));
        var expired = client((path, data, secret) -> ok(("""
                {"id":"%s","agentId":"%s","siteId":"%s",
                 "issuedAt":"%s","expiresAt":"%s"}
                """).formatted(CHALLENGE, AGENT, SITE, NOW.minusSeconds(30), NOW).getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> expired.report(() -> {
            inventories.incrementAndGet();
            return inventory();
        }));
        var duplicate = client((path, data, secret) -> ok("""
                {"id":"x","id":"y"}
                """.getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> duplicate.report(AgentChannelClientTest::inventory));
        assertEquals(0, inventories.get());
    }

    @Test
    void reportsOnlyNonExecutionAndRejectsOtherAgentOrExpiredCommand() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        AtomicInteger calls = new AtomicInteger();
        var client = client((path, data, secret) -> {
            assertEquals(SECRET, secret);
            if (calls.incrementAndGet() == 1) {
                assertEquals("/agent-channel/commands/next", path);
                return ok(command(AGENT, NOW.plusSeconds(29)));
            }
            assertEquals("/agent-channel/commands/failure", path);
            var body = JSON.readTree(data);
            assertEquals("UNAVAILABLE", body.get("outcome").asText());
            assertEquals(COMMAND.toString(), body.get("commandId").asText());
            return empty();
        });
        assertTrue(client.rejectNextCommand());
        assertEquals(2, calls.get());
        var wrong = client((path, data, secret) -> ok(command(UUID.randomUUID(), NOW.plusSeconds(29))));
        assertThrows(IOException.class, wrong::rejectNextCommand);
        var expired = client((path, data, secret) -> ok(command(AGENT, NOW)));
        assertThrows(IOException.class, expired::rejectNextCommand);
        var none = client((path, data, secret) -> empty());
        assertFalse(none.rejectNextCommand());
    }

    @Test
    void acceptsOnlyCurrentBoundScanCommandsAndRejectsReplay() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        byte[] scan = ("{\"type\":\"IPV4_SCAN\",\"commandId\":\"" + COMMAND
                + "\",\"agentId\":\"" + AGENT + "\",\"siteId\":\"" + SITE
                + "\",\"targetCidr\":\"192.0.2.0/24\",\"issuedAt\":\"" + NOW.minusSeconds(1)
                + "\",\"expiresAt\":\"" + NOW.plusSeconds(29) + "\"}").getBytes(StandardCharsets.UTF_8);
        var client = client((path, data, secret) -> {
            assertEquals("/agent-channel/scans/next", path);
            assertEquals(SECRET, secret);
            return ok(scan);
        });
        assertEquals(COMMAND, client.claimNextScan().orElseThrow().commandId());
        assertThrows(IOException.class, client::claimNextScan);

        byte[] wrongSite = new String(scan, StandardCharsets.UTF_8)
                .replace(SITE.toString(), UUID.randomUUID().toString()).getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, client((path, data, secret) -> ok(wrongSite))::claimNextScan);
        byte[] expired = new String(scan, StandardCharsets.UTF_8)
                .replace(NOW.plusSeconds(29).toString(), NOW.toString()).getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class, client((path, data, secret) -> ok(expired))::claimNextScan);
    }

    @Test
    void submitsEvidenceOnlyForThePersistedAgentBinding() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        var evidence = new AgentChannelClient.Evidence(COMMAND, UUID.randomUUID(), AGENT, SITE,
                "192.0.2.10", "AA:BB:CC:DD:EE:01", 3, "192.0.2.2", "Ethernet",
                NOW.plusSeconds(29));
        var client = client((path, data, secret) -> {
            assertEquals("/agent-channel/evidence", path);
            assertEquals(SECRET, secret);
            var body = JSON.readTree(data);
            assertEquals(COMMAND.toString(), body.get("commandId").asText());
            assertEquals("192.0.2.10", body.get("address").asText());
            assertEquals(3, body.get("interfaceIndex").asInt());
            var received = new ObjectMapper().registerModule(new JavaTimeModule())
                    .readValue(data, AgentEvidenceEnvelope.Received.class);
            assertEquals(new AgentEvidenceEnvelope.Received(evidence.commandId(), evidence.checkId(),
                    evidence.agentId(), evidence.siteId(), evidence.address(), evidence.macAddress(),
                    evidence.interfaceIndex(), evidence.localAddress(), evidence.networkInterface(),
                    evidence.commandExpiresAt()), received);
            return empty();
        });
        client.reportEvidence(evidence);

        var wrongAgent = new AgentChannelClient.Evidence(COMMAND, evidence.checkId(), UUID.randomUUID(), SITE,
                evidence.address(), evidence.macAddress(), evidence.interfaceIndex(), evidence.localAddress(),
                evidence.networkInterface(), evidence.commandExpiresAt());
        assertThrows(IOException.class, () -> client.reportEvidence(wrongAgent));
    }

    @Test
    void claimsEvidenceOnceAndReportsTheObservedInterfaceAndMac() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        AtomicInteger calls = new AtomicInteger();
        var client = client((path, data, secret) -> {
            assertEquals(SECRET, secret);
            int call = calls.incrementAndGet();
            if (call == 1) {
                assertEquals("/agent-channel/commands/next", path);
                return ok(command(AGENT, NOW.plusSeconds(29)));
            }
            if (call == 2) {
                assertEquals("/agent-channel/evidence", path);
                var body = JSON.readTree(data);
                assertEquals("192.0.2.1", body.get("address").asText());
                assertEquals("AA:BB:CC:DD:EE:01", body.get("macAddress").asText());
                assertEquals("192.0.2.2", body.get("localAddress").asText());
                return empty();
            }
            return ok(command(AGENT, NOW.plusSeconds(29)));
        });

        var command = client.claimNextEvidenceCommand().orElseThrow();
        assertEquals(AGENT, command.agentId());
        assertEquals(SITE, command.siteId());
        client.reportEvidence(command, new WindowsScanExecutor.Observation(
                1, "192.0.2.2", "192.0.2.1", "AA:BB:CC:DD:EE:01", NOW), "Ethernet");
        assertThrows(IOException.class, client::claimNextEvidenceCommand);
        assertEquals(3, calls.get());
    }

    @Test
    void refusesReplayAfterLostResponseRestartAndCredentialRenewal() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        AtomicInteger failures = new AtomicInteger();
        AgentChannelClient.Requester requester = (path, data, secret) -> switch (path) {
            case "/agent-channel/commands/next" -> ok(command(AGENT, NOW.plusSeconds(29)));
            case "/agent-channel/commands/failure" -> {
                failures.incrementAndGet();
                throw new IOException("Resposta perdida");
            }
            case "/agent-channel/renew" -> ok(binding(AGENT, SITE, NEXT_SECRET));
            default -> throw new AssertionError(path);
        };
        assertThrows(IOException.class, client(requester)::rejectNextCommand);
        var restarted = client(requester);
        assertThrows(IOException.class, restarted::rejectNextCommand);
        restarted.renew(CODE);
        assertThrows(IOException.class, client(requester)::rejectNextCommand);
        assertEquals(1, failures.get());
    }

    @Test
    void doesNotRespondWhenReplayStateCannotBePersisted() {
        store.data = binding(AGENT, SITE, SECRET);
        var failing = new AgentChannelClient.Store() {
            @Override public byte[] load() { return store.load(); }
            @Override public void store(byte[] data) throws IOException { throw new IOException("Disco indisponível"); }
            @Override public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                    throws IOException, InterruptedException { return operation.run(); }
        };
        AtomicInteger failures = new AtomicInteger();
        var client = new AgentChannelClient(failing, (path, data, secret) -> {
            if (path.equals("/agent-channel/commands/failure")) {
                failures.incrementAndGet();
                return empty();
            }
            return ok(command(AGENT, NOW.plusSeconds(29)));
        }, clock);
        assertThrows(IOException.class, client::rejectNextCommand);
        assertEquals(0, failures.get());
    }

    @Test
    void rejectsClockRollbackAndDoesNotEvictUnexpiredCommands() throws Exception {
        store.data = binding(AGENT, SITE, SECRET);
        AtomicInteger requests = new AtomicInteger();
        AgentChannelClient.Requester requester = (path, data, secret) -> {
            if (path.equals("/agent-channel/commands/failure")) return empty();
            return ok(command(UUID.randomUUID(), NOW.minusSeconds(1), NOW.plusSeconds(29)));
        };
        var client = client(requester);
        for (int i = 0; i < 8; i++) assertTrue(client.rejectNextCommand());
        assertTrue(store.data.length <= 1024);
        assertThrows(IOException.class, client::rejectNextCommand);

        var rollback = new AgentChannelClient(store, (path, data, secret) -> {
            requests.incrementAndGet();
            return ok(command(UUID.randomUUID(), NOW.minusSeconds(1), NOW.plusSeconds(29)));
        }, Clock.fixed(NOW.minusMillis(500), ZoneOffset.UTC));
        assertThrows(IOException.class, rollback::rejectNextCommand);
        assertEquals(1, requests.get());

        Instant later = NOW.plusSeconds(30);
        var afterExpiry = new AgentChannelClient(store, (path, data, secret) ->
                path.equals("/agent-channel/commands/next")
                        ? ok(command(UUID.randomUUID(), later, later.plusSeconds(30))) : empty(),
                Clock.fixed(later, ZoneOffset.UTC));
        assertTrue(afterExpiry.rejectNextCommand());
    }

    @Test
    void refusesCorruptedReplayState() {
        store.data = new String(binding(AGENT, SITE, SECRET), StandardCharsets.UTF_8)
                .replace("}", ",\"consumed\":null,\"replayClock\":null}").getBytes(StandardCharsets.UTF_8);
        var client = client((path, data, secret) -> { throw new AssertionError("Requisição inesperada"); });
        assertThrows(IOException.class, client::rejectNextCommand);
    }

    @Test
    void failedSecureStorageDoesNotReportPairingSuccess() {
        var failing = new AgentChannelClient.Store() {
            @Override public byte[] load() { return null; }
            @Override public void store(byte[] data) throws IOException { throw new IOException("falha sintética"); }
            @Override public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                    throws IOException, InterruptedException { return operation.run(); }
        };
        var client = new AgentChannelClient(failing, (path, data, secret) -> ok(binding(AGENT, SITE, SECRET)), clock);
        var exception = assertThrows(IOException.class, () -> client.pair(CODE));
        assertTrue(exception.getMessage().contains("revogue"));
    }

    @Test
    void doesNotStoreAnAlreadyExpiredNewCredential() {
        var client = client((path, data, secret) -> ok(
                new String(binding(AGENT, SITE, SECRET), StandardCharsets.UTF_8)
                        .replace("2030-01-31T00:00:00Z", NOW.toString()).getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> client.pair(CODE));
        assertEquals(null, store.data);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void persistsTheBindingWithDpapiAndReloadsItForCommunication(@TempDir Path directory) throws Exception {
        makePrivate(directory);
        var protectedStore = new WindowsCredentialStore(directory);
        AgentChannelClient.Store actual = new AgentChannelClient.Store() {
            @Override public byte[] load() throws IOException, InterruptedException {
                return Files.notExists(directory.resolve("credential.bin")) ? null : protectedStore.load();
            }
            @Override public void store(byte[] data) throws IOException, InterruptedException {
                AgentCommunicationConfiguration.persistCredential(directory, () -> {
                    protectedStore.store(data);
                    return null;
                });
            }
            @Override public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                    throws IOException, InterruptedException {
                return AgentCommunicationConfiguration.withCredentialLock(directory, operation);
            }
        };
        AgentChannelClient.Requester requester = (path, data, secret) -> switch (path) {
            case "/agent-channel/pair" -> ok(binding(AGENT, SITE, SECRET));
            case "/agent-channel/status/challenge" -> {
                assertEquals(SECRET, secret);
                yield ok(challenge(AGENT, SITE));
            }
            case "/agent-channel/status/inventory" -> empty();
            case "/agent-channel/commands/next" -> ok(command(AGENT, NOW.plusSeconds(29)));
            case "/agent-channel/commands/failure" -> empty();
            default -> throw new AssertionError("Requisição inesperada");
        };
        var client = new AgentChannelClient(actual, requester, clock);
        client.pair(CODE);
        assertFalse(new String(Files.readAllBytes(directory.resolve("credential.bin")),
                StandardCharsets.ISO_8859_1).contains(SECRET));
        assertTrue(client.report(AgentChannelClientTest::inventory));
        assertTrue(client.rejectNextCommand());
        assertThrows(IOException.class, new AgentChannelClient(actual, requester, clock)::rejectNextCommand);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void refusesReplayInANewProcessWithDpapi(@TempDir Path directory) throws Exception {
        makePrivate(directory);
        new WindowsCredentialStore(directory).store(binding(AGENT, SITE, SECRET));
        AgentCommunicationConfiguration.withCredentialLock(directory, () -> {
            runReplayProcess(directory, 1);
            return null;
        });
        runReplayProcess(directory, 0);
        runReplayProcess(directory, 2);
    }

    private static void makePrivate(Path directory) throws IOException {
        var view = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build()));
    }

    private static void runReplayProcess(Path directory, int expected) throws IOException, InterruptedException {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        Process process = new ProcessBuilder(java.toString(), "-cp", System.getProperty("java.class.path"),
                ReplayProcess.class.getName(), directory.toString(), AGENT.toString(), SITE.toString(),
                COMMAND.toString()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Processo de teste não terminou");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(expected, process.exitValue(), output);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public static final class ReplayProcess {
        public static void main(String[] args) throws Exception {
            Path directory = Path.of(args[0]);
            var protectedStore = new WindowsCredentialStore(directory);
            AgentChannelClient.Store actual = new AgentChannelClient.Store() {
                @Override public byte[] load() throws IOException, InterruptedException {
                    return protectedStore.load();
                }
                @Override public void store(byte[] data) throws IOException, InterruptedException {
                    AgentCommunicationConfiguration.persistCredential(directory, () -> {
                        protectedStore.store(data);
                        return null;
                    });
                }
                @Override public <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                        throws IOException, InterruptedException {
                    return AgentCommunicationConfiguration.withCredentialLock(directory, operation);
                }
            };
            byte[] command = ("{\"type\":\"IDENTITY_EVIDENCE\",\"commandId\":\"" + args[3]
                    + "\",\"checkId\":\"" + UUID.randomUUID() + "\",\"agentId\":\"" + args[1]
                    + "\",\"siteId\":\"" + args[2] + "\",\"targetCidr\":\"192.0.2.0/24\","
                    + "\"address\":\"192.0.2.1\",\"issuedAt\":\"" + NOW.minusSeconds(1)
                    + "\",\"expiresAt\":\"" + NOW.plusSeconds(29) + "\"}").getBytes(StandardCharsets.UTF_8);
            var client = new AgentChannelClient(actual, (path, data, secret) ->
                    path.equals("/agent-channel/commands/next") ? ok(command) : empty(),
                    Clock.fixed(NOW, ZoneOffset.UTC));
            try {
                client.rejectNextCommand();
            } catch (IOException exception) {
                if (!exception.getMessage().contains("repetido")) throw exception;
                System.exit(2);
            }
        }
    }

    private AgentChannelClient client(AgentChannelClient.Requester requester) {
        return new AgentChannelClient(store, requester, clock);
    }

    private static AgentSecureTransport.Response ok(byte[] data) {
        return new AgentSecureTransport.Response(200, data);
    }

    private static AgentSecureTransport.Response empty() {
        return new AgentSecureTransport.Response(204, new byte[0]);
    }

    private static byte[] binding(UUID agent, UUID site, String secret) {
        return ("{\"agentId\":\"" + agent + "\",\"siteId\":\"" + site + "\",\"secret\":\"" + secret
                + "\",\"expiresAt\":\"2030-01-31T00:00:00Z\"}").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] challenge(UUID agent, UUID site) {
        return ("{\"id\":\"" + CHALLENGE + "\",\"agentId\":\"" + agent + "\",\"siteId\":\"" + site
                + "\",\"issuedAt\":\"" + NOW + "\",\"expiresAt\":\"" + NOW.plusSeconds(30) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] command(UUID agent, Instant expires) {
        return command(COMMAND, agent, NOW.minusSeconds(1), expires);
    }

    private static byte[] command(UUID command, Instant issued, Instant expires) {
        return command(command, AGENT, issued, expires);
    }

    private static byte[] command(UUID command, UUID agent, Instant issued, Instant expires) {
        return ("{\"type\":\"IDENTITY_EVIDENCE\",\"commandId\":\"" + command + "\",\"checkId\":\""
                + UUID.randomUUID() + "\",\"agentId\":\"" + agent + "\",\"siteId\":\"" + SITE
                + "\",\"targetCidr\":\"192.0.2.0/24\",\"address\":\"192.0.2.1\",\"issuedAt\":\""
                + issued + "\",\"expiresAt\":\"" + expires + "\"}").getBytes(StandardCharsets.UTF_8);
    }

    private static WindowsAgentStatus.Report inventory() {
        return new WindowsAgentStatus.Report(NOW, WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, List.of());
    }

    private static final class MemoryStore implements AgentChannelClient.Store {
        byte[] data;
        byte[] lastInput;
        @Override public byte[] load() { return data == null ? null : data.clone(); }
        @Override public void store(byte[] value) {
            data = value.clone();
            lastInput = value;
        }
        @Override public synchronized <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                throws IOException, InterruptedException {
            return operation.run();
        }
    }
}
