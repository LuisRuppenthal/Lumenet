package br.com.lumenet.check;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import br.com.lumenet.device.AllowedTargetPolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
        assertEquals("192.0.2.10", outcome.checkedAddress());
        assertTrue(outcome.latencyMs() >= 0);
        assertEquals(3000, receivedTimeout.get());
    }

    @Test
    void retainsCheckedAddressWhenTheProbeFails() {
        AllowedTargetPolicy policy = new AllowedTargetPolicy(List.of("192.0.2.0/24"), false);
        IcmpChecker noResponse = new IcmpChecker(policy, (address, timeout) -> false);
        IcmpChecker failed = new IcmpChecker(policy, (address, timeout) -> {
            throw new IOException("falha sintética");
        });

        assertEquals("192.0.2.10", noResponse.check("192.0.2.10", 1000).checkedAddress());
        assertEquals("192.0.2.10", failed.check("192.0.2.10", 1000).checkedAddress());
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
        assertNull(outcome.checkedAddress());
        assertEquals(0, probes.get());
    }
}
