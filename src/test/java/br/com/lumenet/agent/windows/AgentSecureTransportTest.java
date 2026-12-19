package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentSecureTransportTest {

    private static final char[] PASSWORD = "synthetic-password".toCharArray();
    private static final byte[] REQUEST = "{\"teste\":true}".getBytes(StandardCharsets.UTF_8);
    private static final byte[] RESPONSE = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
    private static final String CREDENTIAL = "A".repeat(43);

    @TempDir
    static Path directory;

    private static HttpsServer server;
    private static SSLContext trustedContext;
    private static final AtomicReference<String> authorization = new AtomicReference<>();
    private static final AtomicInteger redirectedRequests = new AtomicInteger();
    private static final CountDownLatch slowStarted = new CountDownLatch(1);
    private static final CountDownLatch slowRelease = new CountDownLatch(1);

    @BeforeAll
    static void startServer() throws Exception {
        Path keystorePath = directory.resolve("test-keystore.p12");
        String executable = System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", executable);
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "server",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "1",
                "-dname", "CN=localhost", "-ext", "SAN=dns:localhost",
                "-storetype", "PKCS12", "-keystore", keystorePath.toString(),
                "-storepass", new String(PASSWORD), "-keypass", new String(PASSWORD), "-noprompt")
                .redirectErrorStream(true).start();
        if (!process.waitFor(Duration.ofSeconds(30).toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            throw new IOException("Não foi possível gerar o certificado sintético no prazo");
        }
        if (process.exitValue() != 0) {
            throw new IOException("Não foi possível gerar o certificado sintético");
        }

        KeyStore keystore = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(keystorePath)) {
            keystore.load(input, PASSWORD);
        }
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(keystore, PASSWORD);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(keystore);
        SSLContext serverContext = SSLContext.getInstance("TLS");
        serverContext.init(keys.getKeyManagers(), null, null);
        trustedContext = SSLContext.getInstance("TLS");
        trustedContext.init(null, trust.getTrustManagers(), null);

        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serverContext));
        server.createContext("/request", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(200, RESPONSE.length);
            try (var output = exchange.getResponseBody()) {
                output.write(RESPONSE);
            }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/capture");
            exchange.sendResponseHeaders(307, -1);
            exchange.close();
        });
        server.createContext("/capture", exchange -> {
            redirectedRequests.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.createContext("/large", exchange -> {
            byte[] body = new byte[256 * 1024 + 1];
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.createContext("/limit", exchange -> {
            byte[] body = new byte[256 * 1024];
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.createContext("/slow", exchange -> {
            exchange.sendResponseHeaders(200, 0);
            try (var output = exchange.getResponseBody()) {
                output.write('{');
                output.flush();
                slowStarted.countDown();
                try {
                    if (!slowRelease.await(10, TimeUnit.SECONDS)) {
                        throw new IOException("O teste não liberou a resposta");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Resposta de teste interrompida", exception);
                }
            }
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsCredentialOnlyToTrustedServerWithMatchingHostname() throws Exception {
        AgentSecureTransport transport = new AgentSecureTransport(uri("localhost", "/request"), trustedContext);

        assertArrayEquals(RESPONSE, transport.postJson(REQUEST, CREDENTIAL));
        assertEquals("Bearer " + CREDENTIAL, authorization.get());
    }

    @Test
    void rejectsUntrustedCertificateAndIncorrectHostname() throws Exception {
        AgentSecureTransport untrusted = new AgentSecureTransport(uri("localhost", "/request"));
        AgentSecureTransport wrongHost = new AgentSecureTransport(uri("127.0.0.1", "/request"), trustedContext);

        assertThrows(IOException.class, () -> untrusted.postJson(REQUEST, null));
        assertThrows(IOException.class, () -> wrongHost.postJson(REQUEST, null));
    }

    @Test
    void rejectsPlaintextAndDoesNotFollowRedirects() throws Exception {
        assertThrows(IllegalArgumentException.class,
                () -> new AgentSecureTransport(URI.create("http://localhost/request")));
        AgentSecureTransport transport = new AgentSecureTransport(uri("localhost", "/redirect"), trustedContext);

        assertThrows(IOException.class, () -> transport.postJson(REQUEST, CREDENTIAL));
        assertEquals(0, redirectedRequests.get());
        assertThrows(IllegalArgumentException.class,
                () -> transport.postJsonResponse("//outro-servidor/exfiltrar", REQUEST, CREDENTIAL));
    }

    @Test
    void rejectsMalformedCredentialsWithoutEchoingThem() {
        AgentSecureTransport transport = new AgentSecureTransport(uri("localhost", "/request"), trustedContext);
        String invalid = "segredo-invalido\r\n";

        var exception = assertThrows(IllegalArgumentException.class, () -> transport.postJson(REQUEST, invalid));
        org.junit.jupiter.api.Assertions.assertFalse(exception.getMessage().contains(invalid));
    }

    @Test
    void rejectsOversizedResponses() {
        AgentSecureTransport transport = new AgentSecureTransport(uri("localhost", "/large"), trustedContext);

        assertThrows(IOException.class, () -> transport.postJson(REQUEST, null));
    }

    @Test
    void acceptsResponseExactlyAtSizeLimit() throws Exception {
        AgentSecureTransport transport = new AgentSecureTransport(uri("localhost", "/limit"), trustedContext);

        assertEquals(256 * 1024, transport.postJson(REQUEST, null).length);
    }

    @Test
    void limitsTimeSpentReadingTheResponseBody() {
        AgentSecureTransport transport = new AgentSecureTransport(
                uri("localhost", "/slow"), trustedContext, Duration.ofSeconds(2));
        try {
            assertThrows(java.net.http.HttpTimeoutException.class, () -> transport.postJson(REQUEST, null));
            assertEquals(0, slowStarted.getCount());
        } finally {
            slowRelease.countDown();
        }
    }

    private static URI uri(String host, String path) {
        return URI.create("https://" + host + ":" + server.getAddress().getPort() + path);
    }
}
