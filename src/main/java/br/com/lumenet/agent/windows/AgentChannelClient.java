package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import br.com.lumenet.agent.windows.scan.WindowsScanExecutor;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

/**
 * Comunicação autenticada sem execução de sondas. O canal local de pareamento
 * deve fornecer os códigos diretamente aos métodos de pareamento e renovação.
 */
public final class AgentChannelClient {
    private static final Duration MAX_COMMAND_LIFETIME = Duration.ofSeconds(30);
    private static final int MAX_RECORDED_COMMANDS = 8;
    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private final Store store;
    private final Requester requester;
    private final Clock clock;

    public AgentChannelClient(URI server, Store store) {
        this(store, new HttpsRequester(server), Clock.systemUTC());
    }

    AgentChannelClient(Store store, Requester requester, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.requester = Objects.requireNonNull(requester);
        this.clock = Objects.requireNonNull(clock);
    }

    public synchronized void pair(String code) throws IOException, InterruptedException {
        requireCode(code);
        store.withLock(() -> {
            if (load() != null) {
                throw new IOException("Já existe uma credencial protegida; revogue-a antes de parear novamente");
            }
            var response = send("/agent-channel/pair", new PairRequest(code), null, 200);
            Binding binding = parseBinding(response, null, false);
            requireNewBinding(binding);
            save(binding);
            return null;
        });
    }

    public synchronized void renew(String code) throws IOException, InterruptedException {
        requireCode(code);
        store.withLock(() -> {
            Binding previous = requireBinding();
            var response = send("/agent-channel/renew",
                    new RenewalRequest(previous.agentId(), previous.siteId(), code), previous.secret(), 200);
            Binding renewed = parseBinding(response, previous, false);
            requireNewBinding(renewed);
            save(new Binding(renewed.agentId(), renewed.siteId(), renewed.secret(), renewed.expiresAt(),
                    previous.replayClock(), previous.consumed()));
            return null;
        });
    }

    public synchronized boolean report(Inventory inventory) throws IOException, InterruptedException {
        return store.withLock(() -> reportLocked(inventory));
    }

    private boolean reportLocked(Inventory inventory) throws IOException, InterruptedException {
        Binding binding = load();
        if (binding == null) {
            return false;
        }
        Identity identity = new Identity(binding.agentId(), binding.siteId());
        JsonNode challenge = json(send("/agent-channel/status/challenge", identity, binding.secret(), 200));
        UUID id = uuid(challenge, "id");
        if (!binding.agentId().equals(uuid(challenge, "agentId"))
                || !binding.siteId().equals(uuid(challenge, "siteId"))) {
            throw invalidResponse();
        }
        Instant issued = instant(challenge, "issuedAt");
        Instant expires = instant(challenge, "expiresAt");
        Instant now = clock.instant();
        if (!expires.isAfter(issued) || Duration.between(issued, expires).compareTo(MAX_COMMAND_LIFETIME) > 0
                || issued.isAfter(now) && Duration.between(now, issued).compareTo(MAX_COMMAND_LIFETIME) > 0
                || !now.isBefore(expires)) {
            throw invalidResponse();
        }
        WindowsAgentStatus.Report report = inventory.snapshot();
        send("/agent-channel/status/inventory",
                new InventoryRequest(binding.agentId(), binding.siteId(), id, report), binding.secret(), 204);
        return true;
    }

    public synchronized boolean rejectNextCommand() throws IOException, InterruptedException {
        return store.withLock(this::rejectNextCommandLocked);
    }

    public synchronized Optional<EvidenceCommand> claimNextEvidenceCommand() throws IOException, InterruptedException {
        return store.withLock(this::claimNextEvidenceCommandLocked);
    }

    public synchronized Optional<ScanCommand> claimNextScan() throws IOException, InterruptedException {
        return store.withLock(this::claimNextScanLocked);
    }

    public synchronized void reportScan(ScanCommand command, boolean complete, String reason, int candidateCount)
            throws IOException, InterruptedException {
        Objects.requireNonNull(command);
        store.withLock(() -> {
            Binding binding = requireBinding();
            if (!binding.agentId().equals(command.agentId()) || !binding.siteId().equals(command.siteId())
                    || candidateCount < 0 || candidateCount > 256
                    || complete && reason != null
                    || !complete && (reason == null || reason.isBlank() || candidateCount != 0)) {
                throw invalidResponse();
            }
            send("/agent-channel/scans/" + command.commandId() + "/result",
                    new ScanResult(binding.agentId(), binding.siteId(), command.expiresAt(),
                            complete, candidateCount, reason), binding.secret(), 204);
            return null;
        });
    }

    public synchronized void reportEvidence(Evidence evidence)
            throws IOException, InterruptedException {
        Objects.requireNonNull(evidence);
        store.withLock(() -> {
            Binding binding = requireBinding();
            if (!binding.agentId().equals(evidence.agentId()) || !binding.siteId().equals(evidence.siteId())) {
                throw invalidResponse();
            }
            send("/agent-channel/evidence", evidence, binding.secret(), 204);
            return null;
        });
    }

    public synchronized void reportEvidence(EvidenceCommand command,
                                            WindowsScanExecutor.Observation observation,
                                            String networkInterface) throws IOException, InterruptedException {
        Objects.requireNonNull(command);
        Objects.requireNonNull(observation);
        if (!command.address().equals(observation.address())
                || command.address().equals(observation.localAddress())
                || networkInterface == null || networkInterface.isBlank()) {
            throw invalidResponse();
        }
        reportEvidence(new Evidence(command.commandId(), command.checkId(), command.agentId(),
                command.siteId(), observation.address(), observation.macAddress(), observation.interfaceIndex(),
                observation.localAddress(), networkInterface, command.expiresAt()));
    }

    public synchronized void reportEvidenceFailure(EvidenceCommand command) throws IOException, InterruptedException {
        Objects.requireNonNull(command);
        store.withLock(() -> {
            Binding binding = requireBinding();
            if (!binding.agentId().equals(command.agentId()) || !binding.siteId().equals(command.siteId())) {
                throw invalidResponse();
            }
            send("/agent-channel/commands/failure",
                    new Failure(binding.agentId(), binding.siteId(), command.commandId(),
                            command.expiresAt(), "UNAVAILABLE"), binding.secret(), 204);
            return null;
        });
    }

    public synchronized void finishScan(ScanCommand command) throws IOException, InterruptedException {
        Objects.requireNonNull(command);
        store.withLock(() -> {
            Binding binding = requireBinding();
            if (!binding.agentId().equals(command.agentId()) || !binding.siteId().equals(command.siteId())) {
                throw invalidResponse();
            }
            send("/agent-channel/scans/" + command.commandId() + "/finish",
                    new Identity(binding.agentId(), binding.siteId()), binding.secret(), 204);
            return null;
        });
    }

    private boolean rejectNextCommandLocked() throws IOException, InterruptedException {
        Optional<EvidenceCommand> command = claimNextEvidenceCommandLocked();
        if (command.isEmpty()) {
            return false;
        }
        Binding binding = requireBinding();
        EvidenceCommand claimed = command.orElseThrow();
        send("/agent-channel/commands/failure",
                new Failure(binding.agentId(), binding.siteId(), claimed.commandId(),
                        claimed.expiresAt(), "UNAVAILABLE"), binding.secret(), 204);
        return true;
    }

    private Optional<EvidenceCommand> claimNextEvidenceCommandLocked() throws IOException, InterruptedException {
        Binding binding = requireBinding();
        AgentSecureTransport.Response response = request("/agent-channel/commands/next",
                new Identity(binding.agentId(), binding.siteId()), binding.secret());
        if (response.statusCode() == 204 && response.body().length == 0) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw invalidResponse();
        }
        JsonNode command = json(response.body());
        if (!"IDENTITY_EVIDENCE".equals(text(command, "type"))
                || !binding.agentId().equals(uuid(command, "agentId"))
                || !binding.siteId().equals(uuid(command, "siteId"))) {
            throw invalidResponse();
        }
        UUID commandId = uuid(command, "commandId");
        UUID checkId = uuid(command, "checkId");
        String targetCidr = text(command, "targetCidr");
        String address = text(command, "address");
        Instant issued = instant(command, "issuedAt");
        Instant expires = instant(command, "expiresAt");
        Instant now = clock.instant();
        if (!expires.isAfter(issued) || Duration.between(issued, expires).compareTo(MAX_COMMAND_LIFETIME) > 0
                || now.isBefore(issued) || !now.isBefore(expires)) {
            throw invalidResponse();
        }
        if (binding.replayClock() != null && now.isBefore(binding.replayClock())) {
            throw new IOException("Relógio do agente retrocedeu; comandos suspensos");
        }
        Map<UUID, Instant> consumed = new LinkedHashMap<>(binding.consumed());
        consumed.entrySet().removeIf(entry -> !now.isBefore(entry.getValue()));
        if (consumed.containsKey(commandId)) {
            throw new IOException("Comando repetido recusado");
        }
        if (consumed.size() >= MAX_RECORDED_COMMANDS) {
            throw new IOException("Limite de comandos protegidos atingido; comando recusado");
        }
        consumed.put(commandId, expires);
        save(new Binding(binding.agentId(), binding.siteId(), binding.secret(), binding.expiresAt(), now, consumed),
                "Não foi possível registrar o comando; operação recusada");
        return Optional.of(new EvidenceCommand(commandId, checkId, binding.agentId(), binding.siteId(),
                targetCidr, address, issued, expires));
    }

    private Optional<ScanCommand> claimNextScanLocked() throws IOException, InterruptedException {
        Binding binding = requireBinding();
        AgentSecureTransport.Response response = request("/agent-channel/scans/next",
                new Identity(binding.agentId(), binding.siteId()), binding.secret());
        if (response.statusCode() == 204 && response.body().length == 0) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw invalidResponse();
        }
        JsonNode scan = json(response.body());
        if (!"IPV4_SCAN".equals(text(scan, "type"))
                || !binding.agentId().equals(uuid(scan, "agentId"))
                || !binding.siteId().equals(uuid(scan, "siteId"))) {
            throw invalidResponse();
        }
        UUID commandId = uuid(scan, "commandId");
        String targetCidr = text(scan, "targetCidr");
        Instant issued = instant(scan, "issuedAt");
        Instant expires = instant(scan, "expiresAt");
        Instant now = clock.instant();
        if (!expires.isAfter(issued) || Duration.between(issued, expires).compareTo(MAX_COMMAND_LIFETIME) > 0
                || now.isBefore(issued) || !now.isBefore(expires)) {
            throw invalidResponse();
        }
        if (binding.replayClock() != null && now.isBefore(binding.replayClock())) {
            throw new IOException("Relógio do agente retrocedeu; comandos suspensos");
        }
        Map<UUID, Instant> consumed = new LinkedHashMap<>(binding.consumed());
        consumed.entrySet().removeIf(entry -> !now.isBefore(entry.getValue()));
        if (consumed.containsKey(commandId)) {
            throw new IOException("Comando repetido recusado");
        }
        if (consumed.size() >= MAX_RECORDED_COMMANDS) {
            throw new IOException("Limite de comandos protegidos atingido; comando recusado");
        }
        consumed.put(commandId, expires);
        save(new Binding(binding.agentId(), binding.siteId(), binding.secret(), binding.expiresAt(), now, consumed),
                "Não foi possível registrar a busca; operação recusada");
        return Optional.of(new ScanCommand(commandId, binding.agentId(), binding.siteId(), targetCidr, issued, expires));
    }

    private Binding requireBinding() throws IOException, InterruptedException {
        Binding binding = load();
        if (binding == null) {
            throw new IOException("O agente ainda não está pareado");
        }
        return binding;
    }

    private Binding load() throws IOException, InterruptedException {
        byte[] data = store.load();
        if (data == null) {
            return null;
        }
        return parseBinding(data, null, true);
    }

    private void requireNewBinding(Binding binding) throws IOException {
        if (!clock.instant().isBefore(binding.expiresAt())) {
            throw invalidResponse();
        }
    }

    private void save(Binding binding) throws IOException, InterruptedException {
        save(binding, "Não foi possível salvar o vínculo; revogue-o e refaça o pareamento");
    }

    private void save(Binding binding, String failure) throws IOException, InterruptedException {
        byte[] data = JSON.writeValueAsBytes(binding);
        try {
            store.store(data);
        } catch (IOException | IllegalArgumentException exception) {
            throw new IOException(failure, exception);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private Binding parseBinding(byte[] data, Binding previous, boolean stored) throws IOException {
        try {
            JsonNode object = json(data);
            UUID agent = uuid(object, "agentId");
            UUID site = uuid(object, "siteId");
            String secret = text(object, "secret");
            Instant expires = instant(object, "expiresAt");
            if (!secret.matches("[A-Za-z0-9_-]{43}")
                    || previous != null && (!agent.equals(previous.agentId()) || !site.equals(previous.siteId()))) {
                throw invalidResponse();
            }
            JsonNode replay = object.get("consumed");
            JsonNode timestamp = object.get("replayClock");
            Map<UUID, Instant> consumed = new LinkedHashMap<>();
            Instant replayClock = null;
            if (!stored && (replay != null || timestamp != null)) {
                throw invalidResponse();
            }
            if (replay != null) {
                if (!replay.isObject() || replay.size() > MAX_RECORDED_COMMANDS || timestamp == null) {
                    throw invalidResponse();
                }
                if (!timestamp.isNull()) {
                    replayClock = instant(object, "replayClock");
                } else if (!replay.isEmpty()) {
                    throw invalidResponse();
                }
                var fields = replay.fields();
                while (fields.hasNext()) {
                    var entry = fields.next();
                    try {
                        UUID id = UUID.fromString(entry.getKey());
                        if (!id.toString().equals(entry.getKey()) || !entry.getValue().isTextual()) {
                            throw invalidResponse();
                        }
                        consumed.put(id, Instant.parse(entry.getValue().textValue()));
                    } catch (IllegalArgumentException | java.time.DateTimeException exception) {
                        throw invalidResponse();
                    }
                }
            } else if (timestamp != null) {
                throw invalidResponse();
            }
            return new Binding(agent, site, secret, expires, replayClock, consumed);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private byte[] send(String path, Object body, String secret, int expected)
            throws IOException, InterruptedException {
        AgentSecureTransport.Response response = request(path, body, secret);
        if (response.statusCode() != expected || expected == 204 && response.body().length != 0) {
            throw invalidResponse();
        }
        return response.body();
    }

    private AgentSecureTransport.Response request(String path, Object body, String secret)
            throws IOException, InterruptedException {
        byte[] data = JSON.writeValueAsBytes(body);
        try {
            return requester.post(path, data, secret);
        } finally {
            Arrays.fill(data, (byte) 0);
        }
    }

    private static JsonNode json(byte[] data) throws IOException {
        try {
            JsonNode value = JSON.readTree(data);
            if (value == null || !value.isObject()) {
                throw invalidResponse();
            }
            return value;
        } catch (com.fasterxml.jackson.core.JacksonException exception) {
            throw invalidResponse();
        }
    }

    private static String text(JsonNode node, String name) throws IOException {
        JsonNode value = node.get(name);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            throw invalidResponse();
        }
        return value.textValue();
    }

    private static UUID uuid(JsonNode node, String name) throws IOException {
        try {
            return UUID.fromString(text(node, name));
        } catch (IllegalArgumentException exception) {
            throw invalidResponse();
        }
    }

    private static Instant instant(JsonNode node, String name) throws IOException {
        try {
            return Instant.parse(text(node, name));
        } catch (java.time.DateTimeException exception) {
            throw invalidResponse();
        }
    }

    private static void requireCode(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{43}")) {
            throw new IllegalArgumentException("Código inválido");
        }
    }

    private static IOException invalidResponse() {
        return new IOException("Resposta do canal do agente inválida ou fora da validade");
    }

    public interface Store {
        byte[] load() throws IOException, InterruptedException;
        void store(byte[] data) throws IOException, InterruptedException;
        <T> T withLock(LockedOperation<T> operation) throws IOException, InterruptedException;
    }

    @FunctionalInterface
    public interface LockedOperation<T> {
        T run() throws IOException, InterruptedException;
    }

    @FunctionalInterface
    public interface Inventory {
        WindowsAgentStatus.Report snapshot() throws IOException;
    }

    public record ScanCommand(UUID commandId, UUID agentId, UUID siteId, String targetCidr,
                              Instant issuedAt, Instant expiresAt) {
    }

    public record EvidenceCommand(UUID commandId, UUID checkId, UUID agentId, UUID siteId, String targetCidr,
                                  String address, Instant issuedAt, Instant expiresAt) {
    }

    public record Evidence(UUID commandId, UUID checkId, UUID agentId, UUID siteId,
                           String address, String macAddress, int interfaceIndex, String localAddress,
                           String networkInterface, Instant commandExpiresAt) {
    }

    @FunctionalInterface
    interface Requester {
        AgentSecureTransport.Response post(String path, byte[] body, String secret)
                throws IOException, InterruptedException;
    }

    private static final class HttpsRequester implements Requester {
        private final AgentSecureTransport transport;

        private HttpsRequester(URI server) {
            Objects.requireNonNull(server);
            if (server.getRawPath() != null && !server.getRawPath().isEmpty() && !"/".equals(server.getRawPath())) {
                throw new IllegalArgumentException("O endereço do servidor não deve conter caminho");
            }
            this.transport = new AgentSecureTransport(server);
        }

        @Override
        public AgentSecureTransport.Response post(String path, byte[] body, String secret)
                throws IOException, InterruptedException {
            return transport.postJsonResponse(path, body, secret);
        }
    }

    private record Binding(UUID agentId, UUID siteId, String secret, Instant expiresAt,
                           Instant replayClock, Map<UUID, Instant> consumed) {
        @Override public String toString() { return "Binding[credencial protegida]"; }
    }
    private record PairRequest(String code) {
        @Override public String toString() { return "PairRequest[código protegido]"; }
    }
    private record RenewalRequest(UUID agentId, UUID siteId, String code) {
        @Override public String toString() { return "RenewalRequest[código protegido]"; }
    }
    private record Identity(UUID agentId, UUID siteId) {}
    private record InventoryRequest(UUID agentId, UUID siteId, UUID challengeId, WindowsAgentStatus.Report report) {}
    private record Failure(UUID agentId, UUID siteId, UUID commandId, Instant commandExpiresAt, String outcome) {}
    private record ScanResult(UUID agentId, UUID siteId, Instant commandExpiresAt, boolean complete,
                              int candidateCount, String reason) {}
}
