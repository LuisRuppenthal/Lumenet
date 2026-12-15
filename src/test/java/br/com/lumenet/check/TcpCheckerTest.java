package br.com.lumenet.check;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.device.AllowedTargetCidr;
import br.com.lumenet.device.AllowedTargetCidrRepository;
import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
            assertEquals("127.0.0.1", outcome.checkedAddress());
            assertTrue(outcome.latencyMs() >= 0);
            assertTrue(outcome.errorMessage() == null);
        }
    }

    @Test
    void recordsResolvedAddressRatherThanHostLabel() throws Exception {
        InetAddress address = InetAddress.getByAddress(new byte[]{(byte) 192, 0, 2, 10});
        AllowedTargetPolicy policy = mock(AllowedTargetPolicy.class);
        var target = new AllowedTargetPolicy.TargetResolution(List.of(address), null);
        when(policy.resolveTarget("device.example")).thenReturn(target);
        when(policy.resolveTarget("192.0.2.10")).thenReturn(target);
        TcpChecker checker = new TcpChecker(policy, () -> new Socket() {
            @Override
            public void connect(SocketAddress endpoint, int timeout) {
                assertEquals(address, ((InetSocketAddress) endpoint).getAddress());
            }
        });

        assertEquals("192.0.2.10", checker.check("device.example", 443, 1000).checkedAddress());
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
        assertEquals("127.0.0.1", outcome.checkedAddress());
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

    @Test
    void rechecksPersistedPolicyForResolvedAddressesBeforeConnecting() {
        AllowedTargetCidrRepository repository = mock(AllowedTargetCidrRepository.class);
        List<AllowedTargetCidr> allowedCidrs = List.of(
                new AllowedTargetCidr("127.0.0.0/8", "ADMIN"),
                new AllowedTargetCidr("::1/128", "ADMIN")
        );
        AtomicInteger policyReads = new AtomicInteger();
        when(repository.findAll()).thenAnswer(ignored ->
                policyReads.getAndIncrement() == 0 ? allowedCidrs : List.of()
        );
        AtomicInteger connections = new AtomicInteger();
        TcpChecker checker = new TcpChecker(
                new AllowedTargetPolicy(repository, true),
                () -> new Socket() {
                    @Override
                    public void connect(SocketAddress endpoint, int timeout) {
                        connections.incrementAndGet();
                    }
                }
        );

        TcpCheckOutcome outcome = checker.check("localhost", 443, 1000);

        assertFalse(outcome.isSuccess());
        assertTrue(outcome.errorMessage().contains("lista de CIDRs"));
        assertEquals(0, connections.get());
        assertNull(outcome.checkedAddress());
        assertEquals(2, policyReads.get());
    }
}
