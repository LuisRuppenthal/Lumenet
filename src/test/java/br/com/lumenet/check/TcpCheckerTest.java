package br.com.lumenet.check;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.util.List;

import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TcpCheckerTest {

    @Test
    void reportsOpenTcpPortAsSuccessful() throws IOException {
        try (ServerSocket server = new ServerSocket(0)) {
            AllowedTargetPolicy policy =
                    new AllowedTargetPolicy(List.of("127.0.0.0/8"), true);
            TcpChecker checker = new TcpChecker(policy);

            TcpCheckOutcome outcome =
                    checker.check("127.0.0.1", server.getLocalPort(), 1000);

            assertTrue(outcome.isSuccess());
            assertTrue(outcome.latencyMs() >= 0);
            assertTrue(outcome.errorMessage() == null);
        }
    }

    @Test
    void reportsClosedTcpPortAsFailed() throws IOException {
        int closedPort;
        try (ServerSocket server = new ServerSocket(0)) {
            closedPort = server.getLocalPort();
        }

        AllowedTargetPolicy policy =
                new AllowedTargetPolicy(List.of("127.0.0.0/8"), true);
        TcpCheckOutcome outcome =
                new TcpChecker(policy).check("127.0.0.1", closedPort, 1000);

        assertFalse(outcome.isSuccess());
        assertTrue(outcome.errorMessage().contains("conectar"));
    }

    @Test
    void reportsSocketTimeoutAsFailed() {
        AllowedTargetPolicy policy =
                new AllowedTargetPolicy(List.of("127.0.0.0/8"), true);
        TcpChecker checker = new TcpChecker(
                policy,
                () -> new Socket() {
                    @Override
                    public void connect(SocketAddress endpoint, int timeout)
                            throws IOException {
                        throw new SocketTimeoutException("tempo esgotado");
                    }
                }
        );

        TcpCheckOutcome outcome =
                checker.check("127.0.0.1", 443, 25);

        assertFalse(outcome.isSuccess());
        assertTrue(outcome.errorMessage().contains("Tempo limite"));
    }
}
