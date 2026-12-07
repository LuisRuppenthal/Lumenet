package br.com.lumenet.check;

import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IcmpCheckerTest {

    @Test
    void checksReachabilityOfAuthorizedAddressWithoutPort() {
        AtomicInteger receivedTimeout = new AtomicInteger();
        IcmpChecker checker = new IcmpChecker(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeoutMs) -> {
                    assertEquals("192.0.2.10", address.getHostAddress());
                    receivedTimeout.set(timeoutMs);
                    return true;
                }
        );

        TcpCheckOutcome outcome = checker.check("192.0.2.10", 3000);

        assertTrue(outcome.isSuccess());
        assertTrue(outcome.latencyMs() >= 0);
        assertEquals(3000, receivedTimeout.get());
    }

    @Test
    void rejectsAddressOutsideTheAuthorizedPolicyWithoutProbing() {
        AtomicInteger probes = new AtomicInteger();
        IcmpChecker checker = new IcmpChecker(
                new AllowedTargetPolicy(List.of("192.0.2.0/24"), false),
                (address, timeoutMs) -> {
                    probes.incrementAndGet();
                    return true;
                }
        );

        TcpCheckOutcome outcome = checker.check("198.51.100.10", 3000);

        assertFalse(outcome.isSuccess());
        assertEquals(0, probes.get());
    }
}
