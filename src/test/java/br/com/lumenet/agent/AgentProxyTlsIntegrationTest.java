package br.com.lumenet.agent;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import java.util.Base64;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class AgentProxyTlsIntegrationTest {

    private static final String PASSWORD = "synthetic-password";

    @Test
    void nginxForwardsOnlyAgentTrafficThroughMutualTls() throws Exception {
        String nginx = System.getenv("LUMENET_NGINX_TEST_EXE");
        assumeTrue(nginx != null && !nginx.isBlank(), "Nginx de teste não configurado");
        assertTrue(Files.isRegularFile(Path.of(nginx)), "Executável Nginx de teste não encontrado");
        Path dir = Path.of("target", "nginx-proxy-test-" + UUID.randomUUID()).toAbsolutePath();
        Files.createDirectories(dir);
        Process process = null;
        try {
            generateKey(dir, "server", "CN=localhost", "SAN=dns:localhost");
            generateKey(dir, "front", "CN=localhost", "SAN=dns:localhost");
            generateKey(dir, "proxy", "CN=synthetic-proxy", null);
            export(dir, "server");
            export(dir, "front");
            export(dir, "proxy");
            importCertificate(dir, "backend-trust.p12", "proxy", "proxy");
            importCertificate(dir, "client-trust.p12", "front", "front");
            writePem(dir, "server", "agent-backend-ca");
            writePem(dir, "front", "agent-server");
            writePem(dir, "proxy", "agent-proxy");
            Files.createDirectories(dir.resolve("logs"));
            Files.createDirectories(dir.resolve("temp"));
            Files.createDirectories(dir.resolve("lumenet-body-temp"));
            Files.createDirectories(dir.resolve("lumenet-proxy-temp"));

            var proxyCertificate = load(dir.resolve("proxy.p12")).getCertificate("proxy");
            String pin = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(proxyCertificate.getEncoded()));
            int backendPort;
            int frontPort;
            try (var backend = new ServerSocket(0); var front = new ServerSocket(0)) {
                backendPort = backend.getLocalPort();
                frontPort = front.getLocalPort();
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
            String config = Files.readString(Path.of("src", "main", "windows-agent", "nginx-agent.conf"))
                    .replace("127.0.0.1:8443", "127.0.0.1:" + frontPort)
                    .replace("127.0.0.1:8444", "127.0.0.1:" + backendPort);
            Files.writeString(dir.resolve("agent.conf"), config);
            String prefix = dir + java.io.File.separator;
            try (var context = new SpringApplicationBuilder(TestApplication.class).run(properties)) {
                Process test = new ProcessBuilder(nginx, "-p", prefix, "-c", "agent.conf", "-t")
                        .redirectErrorStream(true).start();
                String validation = new String(test.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                assertEquals(0, test.waitFor(), validation);
                process = new ProcessBuilder(nginx, "-p", prefix, "-c", "agent.conf",
                        "-g", "daemon off; master_process off;")
                        .redirectErrorStream(true).redirectOutput(dir.resolve("nginx-test.log").toFile()).start();
                var client = client(dir, null);
                String base = "https://localhost:" + frontPort;
                HttpResponse<Void> response = null;
                for (int attempt = 0; attempt < 50 && response == null; attempt++) {
                    try {
                        response = get(client, base + "/agent-channel/probe");
                    } catch (IOException exception) {
                        if (!process.isAlive() || attempt == 49) {
                            throw exception;
                        }
                        Thread.sleep(100);
                    }
                }
                assertEquals(200, response.statusCode());
                assertEquals(404, get(client, base + "/api/private").statusCode());
                assertThrows(IOException.class,
                        () -> get(client, "https://127.0.0.1:" + frontPort + "/agent-channel/probe"));
                assertThrows(IOException.class,
                        () -> get(client, "https://localhost:" + backendPort + "/agent-channel/probe"));
            }
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void writePem(Path dir, String alias, String target) throws Exception {
        KeyStore store = load(dir.resolve(alias + ".p12"));
        var encoder = Base64.getMimeEncoder(64, new byte[]{'\n'});
        String certificate = encoder.encodeToString(store.getCertificate(alias).getEncoded());
        String key = encoder.encodeToString(store.getKey(alias, PASSWORD.toCharArray()).getEncoded());
        Files.writeString(dir.resolve(target + ".crt"),
                "-----BEGIN CERTIFICATE-----\n" + certificate + "\n-----END CERTIFICATE-----\n");
        Files.writeString(dir.resolve(target + ".key"),
                "-----BEGIN PRIVATE KEY-----\n" + key + "\n-----END PRIVATE KEY-----\n");
    }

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

    static HttpClient client(Path dir, String identity) throws Exception {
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

    static KeyStore load(Path file) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (var input = Files.newInputStream(file)) {
            store.load(input, PASSWORD.toCharArray());
        }
        return store;
    }

    static void generateKey(Path dir, String name, String dn, String extension) throws Exception {
        var args = new java.util.ArrayList<>(java.util.List.of("-genkeypair", "-alias", name, "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "2", "-dname", dn, "-storetype", "PKCS12",
                "-keystore", dir.resolve(name + ".p12").toString(), "-storepass", PASSWORD, "-keypass", PASSWORD));
        if (extension != null) {
            args.add("-ext");
            args.add(extension);
        }
        keytool(args.toArray(String[]::new));
    }

    static void export(Path dir, String name) throws Exception {
        keytool("-exportcert", "-alias", name, "-keystore", dir.resolve(name + ".p12").toString(),
                "-storepass", PASSWORD, "-file", dir.resolve(name + ".cer").toString());
    }

    static void importCertificate(Path dir, String store, String alias, String cert) throws Exception {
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
