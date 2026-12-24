package br.com.lumenet.agent;

import java.net.URI;
import java.net.ServerSocket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import br.com.lumenet.LumenetApplication;
import br.com.lumenet.auth.AppUser;
import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import br.com.lumenet.agent.windows.AgentChannelClient;
import br.com.lumenet.agent.windows.AgentChannelTestSupport;
import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import br.com.lumenet.check.CheckOutcome;
import br.com.lumenet.check.CheckRecordingService;
import br.com.lumenet.check.CheckResultRepository;
import br.com.lumenet.check.TcpCheckOutcome;
import br.com.lumenet.device.CheckType;
import br.com.lumenet.device.Device;
import br.com.lumenet.device.DeviceRepository;
import br.com.lumenet.device.DeviceType;
import br.com.lumenet.device.TargetPolicyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "lumenet.agent.channel.enabled=true",
        "lumenet.check.poll-milliseconds=3600000"
})
@Testcontainers(disabledWithoutDocker = true)
class AgentEndpointIntegrationTest {
    private static final int PROXY_PORT = 8444;
    private static final byte[] PROXY_CERTIFICATE = {1, 2, 3};

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private WebApplicationContext context;
    @Autowired
    private JwtTokenService jwt;
    @Autowired
    private ObjectMapper mapper;
    @Autowired
    private AgentBindingService bindings;
    @Autowired
    private AgentStatusService statusService;
    @Autowired
    private AgentEvidenceCheckService evidenceChecks;
    @Autowired
    private CheckRecordingService recording;
    @Autowired
    private CheckResultRepository checks;
    @Autowired
    private DeviceRepository devices;
    @Autowired
    private TargetPolicyService targetPolicy;
    @Autowired
    private JdbcTemplate jdbc;
    private MockMvc admin;
    private MockMvc reader;
    private MockMvc anonymous;
    private MockMvc channel;
    private X509Certificate certificate;

    @BeforeEach
    void setUp() throws Exception {
        admin = JwtTestSupport.withAdminToken(context, jwt);
        reader = JwtTestSupport.withRoleToken(context, jwt, AppUserRole.READER);
        anonymous = JwtTestSupport.withoutToken(context);
        certificate = mock(X509Certificate.class);
        when(certificate.getEncoded()).thenReturn(PROXY_CERTIFICATE);
        String pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(PROXY_CERTIFICATE));
        Object bean = context.getBean("jwtAuthorizationFilter");
        Filter jwtFilter = ((FilterRegistrationBean<?>) bean).getFilter();
        channel = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new AgentProxyBoundary(PROXY_PORT, pin), jwtFilter).build();
    }

    @Test
    void allAdministrativeRoutesRequireAdminAndHttps() throws Exception {
        UUID id = UUID.randomUUID();
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                post("/api/admin/agents/pairing-codes"),
                post("/api/admin/agents/" + id + "/renewal-codes"),
                delete("/api/admin/agents/" + id),
                get("/api/admin/agents/" + id + "/status")
        }) {
            anonymous.perform(request.secure(true)).andExpect(status().isUnauthorized());
        }
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[] {
                post("/api/admin/agents/pairing-codes"),
                post("/api/admin/agents/" + id + "/renewal-codes"),
                delete("/api/admin/agents/" + id),
                get("/api/admin/agents/" + id + "/status")
        }) {
            reader.perform(request.secure(true)).andExpect(status().isForbidden());
        }
        admin.perform(post("/api/admin/agents/pairing-codes")
                        .header("X-Forwarded-Proto", "https"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        admin.perform(post("/api/admin/agents/pairing-codes").secure(true))
                .andExpect(status().isForbidden());
        admin.perform(secureAdmin(get("/api/admin/agents/" + id + "/status")))
                .andExpect(status().isNotFound());
        admin.perform(secureAdmin(get("/api/admin/agents/invalido/status")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void pairingStatusRenewalAndRevocationRequireTheCorrectCredentials() throws Exception {
        JsonNode code = body(admin.perform(secureAdmin(post("/api/admin/agents/pairing-codes")))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
        String pairPath = "/agent-channel/pair";
        String pairBody = mapper.writeValueAsString(new PairPayload(code.get("code").asText()));
        channel.perform(post(pairPath).contentType(MediaType.APPLICATION_JSON).content(pairBody))
                .andExpect(status().isNotFound());
        JsonNode binding = body(channel.perform(proxy(post(pairPath), pairPath)
                        .contentType(MediaType.APPLICATION_JSON).content(pairBody))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
        channel.perform(proxy(post(pairPath), pairPath).contentType(MediaType.APPLICATION_JSON).content(pairBody))
                .andExpect(status().isUnauthorized());
        String agent = binding.get("agentId").asText();
        String site = binding.get("siteId").asText();
        String secret = binding.get("secret").asText();
        String identity = "{\"agentId\":\"" + agent + "\",\"siteId\":\"" + site + "\"}";
        String challengePath = "/agent-channel/status/challenge";
        channel.perform(proxy(post(challengePath), challengePath)
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
        JsonNode challenge = body(channel.perform(proxy(post(challengePath), challengePath)
                        .header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String inventory = """
                {"agentId":"%s","siteId":"%s","challengeId":"%s",
                 "report":{"capturedAt":"%s","networkState":"NO_IPV4_CANDIDATE",
                   "interfaces":[{"name":"synthetic","displayName":"Synthetic","index":1,
                     "up":false,"virtual":false,"ipv4Addresses":[]}]}}
                """.formatted(agent, site, challenge.get("id").asText(), Instant.now());
        String inventoryPath = "/agent-channel/status/inventory";
        channel.perform(proxy(post(inventoryPath), inventoryPath)
                        .header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inventory.replace("NO_IPV4_CANDIDATE", "IPV4_CANDIDATE_PRESENT")))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        channel.perform(proxy(post(inventoryPath), inventoryPath)
                        .header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(inventory))
                .andExpect(status().isNoContent());
        channel.perform(proxy(post(inventoryPath), inventoryPath)
                        .header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(inventory))
                .andExpect(status().isUnauthorized());
        admin.perform(secureAdmin(get("/api/admin/agents/" + agent + "/status")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.reason").value("AVAILABLE"))
                .andExpect(jsonPath("$.currentInventory.networkState").value("NO_IPV4_CANDIDATE"))
                .andExpect(jsonPath("$.currentInventory.limitations[0]").value("IPV4_ONLY"))
                .andExpect(jsonPath("$.currentInventory.interfaces[0].ipv4Candidate").value(false))
                .andExpect(jsonPath("$.currentInventory.interfaces[0].limitations[0]").value("INACTIVE"));

        JsonNode renewal = body(admin.perform(secureAdmin(post("/api/admin/agents/" + agent + "/renewal-codes")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String renewPath = "/agent-channel/renew";
        String renewalBody = mapper.writeValueAsString(new RenewalPayload(agent, site, renewal.get("code").asText()));
        channel.perform(proxy(post(renewPath), renewPath).header("Authorization", "Bearer " + "A".repeat(43))
                        .contentType(MediaType.APPLICATION_JSON).content(renewalBody))
                .andExpect(status().isUnauthorized());
        JsonNode renewed = body(channel.perform(proxy(post(renewPath), renewPath)
                        .header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(renewalBody))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String renewedSecret = renewed.get("secret").asText();
        assertNotEquals(secret, renewedSecret);
        channel.perform(proxy(post(renewPath), renewPath).header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(renewalBody))
                .andExpect(status().isUnauthorized());
        channel.perform(proxy(post(challengePath), challengePath).header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
        admin.perform(secureAdmin(get("/api/admin/agents/" + agent + "/status")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("CREDENTIAL_CHANGED"))
                .andExpect(jsonPath("$.currentInventory").doesNotExist());
        admin.perform(secureAdmin(delete("/api/admin/agents/" + agent))).andExpect(status().isNoContent());
        admin.perform(secureAdmin(get("/api/admin/agents/" + agent + "/status")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("REVOKED"));
        channel.perform(proxy(post(challengePath), challengePath).header("Authorization", "Bearer " + renewedSecret)
                        .contentType(MediaType.APPLICATION_JSON).content(identity))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMalformedInputWithProblemDetails() throws Exception {
        assertEquals(0, context.getBeansOfType(AgentCommandController.class).size());
        String path = "/agent-channel/status/challenge";
        channel.perform(proxy(post(path), path).header("Authorization", "Bearer " + "A".repeat(43))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void evidenceChannelAuthenticatesAndUpdatesOnlyItsCorrelatedCheck() throws Exception {
        targetPolicy.addCidr("192.0.24.0/24", "integration-user");
        var binding = bindings.pair(AppUserRole.ADMIN, "integration-user");
        var challenge = statusService.issueChallenge(binding.agentId(), binding.siteId(), binding.secret());
        var network = new WindowsNetworkInterfaces.LocalInterface("ethernet", "Ethernet", 1, true, false,
                java.util.List.of(new WindowsNetworkInterfaces.Ipv4Address("192.0.24.2", 24)));
        var inventory = new WindowsAgentStatus.Report(challenge.issuedAt(),
                WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, java.util.List.of(network));
        statusService.acceptInventory(binding.agentId(), binding.siteId(), binding.secret(), challenge.id(), inventory);

        Device device = devices.save(new Device("Evidence endpoint " + UUID.randomUUID(), "192.0.24.10",
                "AA:BB:CC:DD:EE:01", DeviceType.SERVER, CheckType.TCP, 443, null, null, 10, 1000));
        Instant now = Instant.now();
        var check = recording.record(device, now, TcpCheckOutcome.successful(5, "192.0.24.10"), now);
        var command = evidenceChecks.issue(binding.agentId(), check.getId());
        var evidence = new AgentEvidenceEnvelope.Received(command.commandId(), check.getId(), binding.agentId(),
                binding.siteId(), command.address(), "AA:BB:CC:DD:EE:01", 1, "192.0.24.2",
                "ethernet", command.expiresAt());
        String path = "/agent-channel/evidence";
        String body = mapper.writeValueAsString(evidence);

        channel.perform(proxy(post(path), path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        channel.perform(proxy(post(path), path).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        channel.perform(proxy(post(path), path).header("Authorization", "Bearer " + binding.secret())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());

        var updated = checks.findById(check.getId()).orElseThrow();
        assertEquals(CheckOutcome.CONFIRMED_SUCCESS, updated.getOutcome());
        assertEquals(check.getId(), updated.getEvidenceCheckId());
    }

    @Test
    void administrativePairingCodeIsAccessibleOverRealHttps() throws Exception {
        Path dir = Path.of("target", "agent-admin-tls-" + UUID.randomUUID()).toAbsolutePath();
        Files.createDirectories(dir);
        Path keyStore = dir.resolve("server.p12");
        try {
            Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                    "-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                    "-validity", "2", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
                    "-storetype", "PKCS12", "-keystore", keyStore.toString(),
                    "-storepass", "synthetic-password", "-keypass", "synthetic-password")
                    .redirectErrorStream(true).start();
            String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, keytool.waitFor(), output);
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(keyStore)) {
                store.load(input, "synthetic-password".toCharArray());
            }
            KeyStore trust = KeyStore.getInstance("PKCS12");
            trust.load(null, null);
            trust.setCertificateEntry("server", store.getCertificate("server"));
            TrustManagerFactory managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            managers.init(trust);
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(null, managers.getTrustManagers(), null);

            try (var server = new SpringApplicationBuilder(LumenetApplication.class).run(
                    "--server.port=0",
                    "--server.address=127.0.0.1",
                    "--server.ssl.key-store=" + keyStore.toUri(),
                    "--server.ssl.key-store-password=synthetic-password",
                    "--server.ssl.key-store-type=PKCS12",
                    "--spring.datasource.url=" + postgres.getJdbcUrl(),
                    "--spring.datasource.username=" + postgres.getUsername(),
                    "--spring.datasource.password=" + postgres.getPassword(),
                    "--spring.flyway.enabled=false",
                    "--lumenet.auth.jwt-secret=test-secret-with-at-least-32-bytes-long",
                    "--lumenet.agent.channel.enabled=true",
                    "--lumenet.check.poll-milliseconds=3600000",
                    "--logging.level.root=ERROR")) {
                int port = ((WebServerApplicationContext) server).getWebServer().getPort();
                String token = jwt.issueToken(new AppUser("integration-user", "unused", AppUserRole.ADMIN));
                var request = HttpRequest.newBuilder(URI.create(
                                "https://localhost:" + port + "/api/admin/agents/pairing-codes"))
                        .header("Authorization", "Bearer " + token)
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                var client = HttpClient.newBuilder().sslContext(ssl).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
                assertEquals(43, body(response.body()).get("code").asText().length());
            }
        } finally {
            Files.deleteIfExists(keyStore);
            Files.deleteIfExists(dir);
        }
    }

    @Test
    void agentPairingEndpointRequiresThePinnedMutualTlsProxy() throws Exception {
        Path dir = Path.of("target", "agent-channel-tls-" + UUID.randomUUID()).toAbsolutePath();
        Files.createDirectories(dir);
        try {
            AgentProxyTlsIntegrationTest.generateKey(dir, "server", "CN=localhost", "SAN=dns:localhost");
            AgentProxyTlsIntegrationTest.generateKey(dir, "proxy", "CN=synthetic-proxy", null);
            AgentProxyTlsIntegrationTest.generateKey(dir, "other", "CN=synthetic-other", null);
            for (String name : new String[]{"server", "proxy", "other"}) {
                AgentProxyTlsIntegrationTest.export(dir, name);
            }
            AgentProxyTlsIntegrationTest.importCertificate(dir, "backend-trust.p12", "proxy", "proxy");
            AgentProxyTlsIntegrationTest.importCertificate(dir, "backend-trust.p12", "other", "other");
            AgentProxyTlsIntegrationTest.importCertificate(dir, "client-trust.p12", "server", "server");
            var cert = AgentProxyTlsIntegrationTest.load(dir.resolve("proxy.p12")).getCertificate("proxy");
            String pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
            int proxyPort;
            try (var socket = new ServerSocket(0)) {
                proxyPort = socket.getLocalPort();
            }
            try (var server = new SpringApplicationBuilder(LumenetApplication.class).run(
                    "--server.port=0",
                    "--server.address=127.0.0.1",
                    "--spring.datasource.url=" + postgres.getJdbcUrl(),
                    "--spring.datasource.username=" + postgres.getUsername(),
                    "--spring.datasource.password=" + postgres.getPassword(),
                    "--spring.flyway.enabled=false",
                    "--lumenet.auth.jwt-secret=test-secret-with-at-least-32-bytes-long",
                    "--lumenet.agent.channel.enabled=true",
                    "--lumenet.agent.commands.enabled=true",
                    "--lumenet.agent.proxy.enabled=true",
                    "--lumenet.agent.proxy.backend-port=" + proxyPort,
                    "--lumenet.agent.proxy.certificate-sha256=" + pin,
                    "--lumenet.agent.proxy.backend-keystore=" + dir.resolve("server.p12"),
                    "--lumenet.agent.proxy.backend-keystore-password=synthetic-password",
                    "--lumenet.agent.proxy.backend-truststore=" + dir.resolve("backend-trust.p12"),
                    "--lumenet.agent.proxy.backend-truststore-password=synthetic-password",
                    "--lumenet.check.poll-milliseconds=3600000",
                    "--logging.level.root=ERROR")) {
                var code = bindings.createPairingCode(AppUserRole.ADMIN, "integration-user");
                String json = mapper.writeValueAsString(new PairPayload(code.code()));
                HttpRequest request = HttpRequest.newBuilder(URI.create(
                                "https://localhost:" + proxyPort + "/agent-channel/pair"))
                        .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json)).build();
                var noCertificate = AgentProxyTlsIntegrationTest.client(dir, null);
                var wrongCertificate = AgentProxyTlsIntegrationTest.client(dir, "other");
                var proxy = AgentProxyTlsIntegrationTest.client(dir, "proxy");
                assertThrows(java.io.IOException.class,
                        () -> noCertificate.send(request, HttpResponse.BodyHandlers.discarding()));
                assertEquals(404, wrongCertificate.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
                var response = proxy.send(request, HttpResponse.BodyHandlers.ofString());
                assertEquals(200, response.statusCode());
                assertEquals("no-store", response.headers().firstValue("Cache-Control").orElse(""));
                assertEquals(43, body(response.body()).get("secret").asText().length());
                assertEquals(401, proxy.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
                JsonNode credential = body(response.body());
                String identity = mapper.writeValueAsString(new AgentCommandController.IdentityRequest(
                        UUID.fromString(credential.get("agentId").asText()),
                        UUID.fromString(credential.get("siteId").asText())));
                HttpRequest next = HttpRequest.newBuilder(URI.create(
                                "https://localhost:" + proxyPort + "/agent-channel/commands/next"))
                        .timeout(Duration.ofSeconds(5)).header("Content-Type", "application/json")
                        .header("Authorization", "Bearer " + credential.get("secret").asText())
                        .POST(HttpRequest.BodyPublishers.ofString(identity)).build();
                assertThrows(java.io.IOException.class,
                        () -> noCertificate.send(next, HttpResponse.BodyHandlers.discarding()));
                assertEquals(404, wrongCertificate.send(next, HttpResponse.BodyHandlers.discarding()).statusCode());
                assertEquals(204, proxy.send(next, HttpResponse.BodyHandlers.discarding()).statusCode());

                class MemoryStore implements AgentChannelClient.Store {
                    byte[] data;
                    @Override public byte[] load() { return data == null ? null : data.clone(); }
                    @Override public void store(byte[] value) { data = value.clone(); }
                    @Override public synchronized <T> T withLock(AgentChannelClient.LockedOperation<T> operation)
                            throws java.io.IOException, InterruptedException {
                        return operation.run();
                    }
                }
                var store = new MemoryStore();
                var agent = AgentChannelTestSupport.client(
                        URI.create("https://localhost:" + proxyPort), store, proxy.sslContext());
                agent.pair(bindings.createPairingCode(AppUserRole.ADMIN, "integration-user").code());
                UUID agentId = UUID.fromString(body(new String(store.data, StandardCharsets.UTF_8)).get("agentId").asText());
                UUID siteId = UUID.fromString(body(new String(store.data, StandardCharsets.UTF_8)).get("siteId").asText());
                assertEquals(true, agent.report(() -> new WindowsAgentStatus.Report(Instant.now(),
                        WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, java.util.List.of())));
                assertEquals(true, statusService.status(agentId, siteId).available());
                assertEquals(false, agent.rejectNextCommand());
                var command = bindings.issueEvidenceCommand(agentId, siteId, UUID.randomUUID(),
                        "192.0.2.5", "192.0.2.0/24");
                assertEquals(true, agent.rejectNextCommand());
                assertEquals("UNAVAILABLE", jdbc.queryForObject(
                        "SELECT outcome FROM agent_command_failure WHERE command_id = ?",
                        String.class, command.commandId()));
                String previousSecret = body(new String(store.data, StandardCharsets.UTF_8)).get("secret").asText();
                agent.renew(bindings.createRenewalCode(agentId, AppUserRole.ADMIN, "integration-user").code());
                assertNotEquals(previousSecret, body(new String(store.data, StandardCharsets.UTF_8)).get("secret").asText());
                assertEquals(AgentStatusService.Availability.CREDENTIAL_CHANGED,
                        statusService.status(agentId, siteId).reason());
                assertEquals(true, agent.report(() -> new WindowsAgentStatus.Report(Instant.now(),
                        WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, java.util.List.of())));
                bindings.revoke(agentId, AppUserRole.ADMIN, "integration-user");
                assertEquals(AgentStatusService.Availability.REVOKED, statusService.status(agentId, siteId).reason());
                assertThrows(java.io.IOException.class, () -> agent.report(() -> new WindowsAgentStatus.Report(
                        Instant.now(), WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, java.util.List.of())));
            }
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private MockHttpServletRequestBuilder proxy(MockHttpServletRequestBuilder request, String path) {
        return request.servletPath(path).secure(true).with(http -> {
            http.setLocalPort(PROXY_PORT);
            http.setAttribute("jakarta.servlet.request.X509Certificate", new X509Certificate[]{certificate});
            return http;
        });
    }

    private static MockHttpServletRequestBuilder secureAdmin(MockHttpServletRequestBuilder request) {
        return request.secure(true).requestAttr("jakarta.servlet.request.cipher_suite", "TLS_TEST");
    }

    private JsonNode body(String json) throws Exception {
        return mapper.readTree(json);
    }

    private record PairPayload(String code) {}
    private record RenewalPayload(String agentId, String siteId, String code) {}
}
