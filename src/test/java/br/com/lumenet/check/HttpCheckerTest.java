package br.com.lumenet.check;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import br.com.lumenet.device.AllowedTargetPolicy;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpCheckerTest {

    private final AllowedTargetPolicy policy =
            new AllowedTargetPolicy(List.of("127.0.0.0/8"), true);

    @Test
    void reportsExpectedHttpStatusAsSuccessful() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();

        try {
            TcpCheckOutcome outcome =
                    new HttpChecker(policy).check("127.0.0.1", server.getAddress().getPort(),
                            "/health", 204, 1000);

            assertTrue(outcome.isSuccess());
            assertEquals("127.0.0.1", outcome.checkedAddress());
            assertTrue(outcome.latencyMs() >= 0);
            assertTrue(outcome.errorMessage() == null);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsDifferentHttpStatusAsFailed() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.start();

        try {
            TcpCheckOutcome outcome =
                    new HttpChecker(policy).check("127.0.0.1", server.getAddress().getPort(),
                            "/health", 200, 1000);

            assertFalse(outcome.isSuccess());
            assertEquals("127.0.0.1", outcome.checkedAddress());
            assertTrue(outcome.errorMessage().contains("Status HTTP recebido"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void reportsConnectionErrorAsFailed() throws IOException {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            closedPort = server.getLocalPort();
        }

        TcpCheckOutcome outcome =
                new HttpChecker(policy).check("127.0.0.1", closedPort, "/health", 200, 1000);

        assertFalse(outcome.isSuccess());
        assertEquals("127.0.0.1", outcome.checkedAddress());
        assertTrue(outcome.errorMessage().contains("conectar"));
    }

    @Test
    void doesNotFollowHttpRedirect() throws IOException {
        AtomicBoolean redirectedRequestReceived = new AtomicBoolean(false);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            redirectedRequestReceived.set(true);
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();

        try {
            TcpCheckOutcome outcome =
                    new HttpChecker(policy).check("127.0.0.1", server.getAddress().getPort(),
                            "/redirect", 200, 1000);

            assertFalse(outcome.isSuccess());
            assertTrue(outcome.errorMessage().contains("Redirecionamento"));
            assertFalse(redirectedRequestReceived.get());
        } finally {
            server.stop(0);
        }
    }
}
