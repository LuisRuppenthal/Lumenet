package br.com.lumenet.agent;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.UUID;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentProxyTlsIntegrationTest {

    private static final String PASSWORD = "synthetic-password";

    @Test
    void mutualTlsAndPinProtectDedicatedLoopbackConnector() throws Exception {
        Path dir = Path.of("target", "agent-proxy-test-" + UUID.randomUUID()).toAbsolutePath();
        Files.createDirectories(dir);
        try {
            generateKey(dir, "server", "CN=localhost", "SAN=dns:localhost");
            generateKey(dir, "proxy", "CN=synthetic-proxy", null);
            generateKey(dir, "other", "CN=synthetic-other", null);
            export(dir, "server");
            export(dir, "proxy");
            export(dir, "other");
            importCertificate(dir, "backend-trust.p12", "proxy", "proxy");
            importCertificate(dir, "backend-trust.p12", "other", "other");
            importCertificate(dir, "client-trust.p12", "server", "server");
            importCertificate(dir, "wrong-server-trust.p12", "other", "other");

            java.security.cert.Certificate proxyCertificate;
            try (var input = Files.newInputStream(dir.resolve("proxy.cer"))) {
                proxyCertificate = CertificateFactory.getInstance("X.509").generateCertificate(input);
            }
            String pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(proxyCertificate.getEncoded()));
            int backendPort;
            try (var socket = new ServerSocket(0)) {
                backendPort = socket.getLocalPort();
            }
            String[] properties = {
                    "--server.port=0",
                    "--server.address=127.0.0.1",
                    "--logging.level.root=ERROR",
                    "--lumenet.agent.proxy.enabled=true",
                    "--lumenet.agent.proxy.backend-port=" + backendPort,
                    "--lumenet.agent.proxy.certificate-sha256=" + pin,
                    "--lumenet.agent.proxy.backend-keystore=" + dir.resolve("server.p12"),
                    "--lumenet.agent.proxy.backend-keystore-password=" + PASSWORD,
                    "--lumenet.agent.proxy.backend-truststore=" + dir.resolve("backend-trust.p12"),
                    "--lumenet.agent.proxy.backend-truststore-password=" + PASSWORD
            };
            try (var context = new SpringApplicationBuilder(TestApplication.class).run(properties)) {
                int webPort = ((WebServerApplicationContext) context).getWebServer().getPort();
                var proxy = client(dir, "proxy");
                var other = client(dir, "other");
                var noCertificate = client(dir, null);
                var untrustedServer = client(dir, "proxy", "wrong-server-trust.p12");
                String agent = "https://localhost:" + backendPort + "/agent-channel/probe";
                assertEquals(200, get(proxy, agent).statusCode());
                assertEquals(404, get(other, agent).statusCode());
                HttpRequest forgedPeer = HttpRequest.newBuilder(URI.create(agent))
                        .header("X-Forwarded-Client-Cert", pin)
                        .header("X-Forwarded-Proto", "https").GET().build();
                assertEquals(404, other.send(forgedPeer, HttpResponse.BodyHandlers.discarding()).statusCode());
                assertThrows(IOException.class, () -> get(noCertificate, agent));
                assertThrows(IOException.class, () -> get(untrustedServer, agent));
                assertThrows(IOException.class,
                        () -> get(proxy, "https://127.0.0.1:" + backendPort + "/agent-channel/probe"));
                assertEquals(404, get(proxy, "https://localhost:" + backendPort + "/api/private").statusCode());
                assertEquals(200, get(HttpClient.newHttpClient(),
                        "http://127.0.0.1:" + webPort + "/api/private").statusCode());
                HttpRequest forged = HttpRequest.newBuilder(URI.create(
                                "http://127.0.0.1:" + webPort + "/agent-channel/probe"))
                        .header("X-Forwarded-Proto", "https")
                        .header("X-Forwarded-Client-Cert", "forjado")
                        .header("Forwarded", "proto=https").GET().build();
                assertEquals(404, HttpClient.newHttpClient().send(forged,
                        HttpResponse.BodyHandlers.discarding()).statusCode());
                assertEquals(400, get(HttpClient.newHttpClient(),
                        "http://127.0.0.1:" + backendPort + "/agent-channel/probe").statusCode());
            }
        } finally {
            try (var paths = Files.walk(dir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.delete(path);
                    } catch (IOException exception) {
                        throw new java.io.UncheckedIOException(exception);
                    }
                });
            }
        }
    }

    private static HttpResponse<Void> get(HttpClient client, String url) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5)).GET().build(),
                HttpResponse.BodyHandlers.discarding());
    }

    private static HttpClient client(Path dir, String identity) throws Exception {
        return client(dir, identity, "client-trust.p12");
    }

    private static HttpClient client(Path dir, String identity, String trustStore) throws Exception {
        KeyStore trust = load(dir.resolve(trustStore));
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(trust);
        KeyManagerFactory km = null;
        if (identity != null) {
            km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            km.init(load(dir.resolve(identity + ".p12")), PASSWORD.toCharArray());
        }
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(km == null ? null : km.getKeyManagers(), tm.getTrustManagers(), null);
        return HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(5)).build();
    }

    private static KeyStore load(Path file) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(file)) {
            store.load(input, PASSWORD.toCharArray());
        }
        return store;
    }

    private static void generateKey(Path dir, String name, String dn, String extension) throws Exception {
        var args = new java.util.ArrayList<>(java.util.List.of("-genkeypair", "-alias", name, "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "2", "-dname", dn, "-storetype", "PKCS12",
                "-keystore", dir.resolve(name + ".p12").toString(), "-storepass", PASSWORD, "-keypass", PASSWORD));
        if (extension != null) {
            args.add("-ext");
            args.add(extension);
        }
        keytool(args.toArray(String[]::new));
    }

    private static void export(Path dir, String name) throws Exception {
        keytool("-exportcert", "-alias", name, "-keystore", dir.resolve(name + ".p12").toString(),
                "-storepass", PASSWORD, "-file", dir.resolve(name + ".cer").toString());
    }

    private static void importCertificate(Path dir, String store, String alias, String cert) throws Exception {
        keytool("-importcert", "-noprompt", "-alias", alias, "-file", dir.resolve(cert + ".cer").toString(),
                "-keystore", dir.resolve(store).toString(), "-storetype", "PKCS12", "-storepass", PASSWORD);
    }

    private static void keytool(String... arguments) throws Exception {
        var command = new java.util.ArrayList<String>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(java.util.List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IllegalStateException("Falha ao criar certificados sintéticos: " + output);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = {
            org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration.class,
            org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration.class,
            org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration.class
    })
    @Import({AgentProxyBoundaryConfiguration.class, TestEndpoints.class})
    static class TestApplication {
    }

    @RestController
    @TestComponent
    static class TestEndpoints {
        @GetMapping("/agent-channel/probe")
        String agent() {
            return "somente teste";
        }

        @GetMapping("/api/private")
        String api() {
            return "somente teste";
        }
    }
}
