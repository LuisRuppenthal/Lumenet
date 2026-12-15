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
import java.util.concurrent.atomic.AtomicInteger;

import com.fasterxml.jackson.databind.ObjectMapper;
import br.com.lumenet.agent.windows.credential.WindowsCredentialStore;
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
    void failedSecureStorageDoesNotReportPairingSuccess() {
        var failing = new AgentChannelClient.Store() {
            @Override public byte[] load() { return null; }
            @Override public void store(byte[] data) throws IOException { throw new IOException("falha sintética"); }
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
        var view = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build()));
        var protectedStore = new WindowsCredentialStore(directory);
        AgentChannelClient.Store actual = new AgentChannelClient.Store() {
            @Override public byte[] load() throws IOException, InterruptedException {
                return Files.notExists(directory.resolve("credential.bin")) ? null : protectedStore.load();
            }
            @Override public void store(byte[] data) throws IOException, InterruptedException {
                protectedStore.store(data);
            }
        };
        var client = new AgentChannelClient(actual, (path, data, secret) -> switch (path) {
            case "/agent-channel/pair" -> ok(binding(AGENT, SITE, SECRET));
            case "/agent-channel/status/challenge" -> {
                assertEquals(SECRET, secret);
                yield ok(challenge(AGENT, SITE));
            }
            case "/agent-channel/status/inventory" -> empty();
            default -> throw new AssertionError("Requisição inesperada");
        }, clock);
        client.pair(CODE);
        assertFalse(new String(Files.readAllBytes(directory.resolve("credential.bin")),
                StandardCharsets.ISO_8859_1).contains(SECRET));
        assertTrue(client.report(AgentChannelClientTest::inventory));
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
        return ("{\"type\":\"IDENTITY_EVIDENCE\",\"commandId\":\"" + COMMAND + "\",\"checkId\":\""
                + UUID.randomUUID() + "\",\"agentId\":\"" + agent + "\",\"siteId\":\"" + SITE
                + "\",\"targetCidr\":\"192.0.2.0/24\",\"address\":\"192.0.2.1\",\"issuedAt\":\""
                + NOW.minusSeconds(1) + "\",\"expiresAt\":\"" + expires + "\"}").getBytes(StandardCharsets.UTF_8);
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
    }
}
