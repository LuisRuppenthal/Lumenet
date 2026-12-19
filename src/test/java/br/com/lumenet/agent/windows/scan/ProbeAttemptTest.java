package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ProbeAttemptTest {
    @Test
    void returnsCompletedResultAndReportsNativeFailure() throws Exception {
        var success = ProbeAttempt.start(() -> "evidência sintética");
        var result = success.await();
        assertEquals(ProbeAttempt.Status.COMPLETED, result.status());
        assertEquals("evidência sintética", result.value());
        assertFalse(success.isActive());

        var failure = new IllegalStateException("Falha sintética");
        var failed = ProbeAttempt.<String>start(() -> { throw failure; });
        var error = failed.await();
        assertEquals(ProbeAttempt.Status.ERROR, error.status());
        assertSame(failure, error.error());
        assertFalse(failed.isActive());
    }

    @Test
    void timeoutDoesNotPretendThatBlockedOperationHasStopped() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        long start = System.nanoTime();
        var probe = ProbeAttempt.start(() -> {
            entered.countDown();
            release.await();
            return "tardia";
        });
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            var result = probe.await();
            assertEquals(ProbeAttempt.Status.TIMEOUT, result.status());
            assertTrue(System.nanoTime() - start >= Duration.ofMillis(250).toNanos());
            assertNull(result.value());
            assertTrue(probe.isActive());
        } finally {
            release.countDown();
        }
        waitUntilStopped(probe);
        assertEquals(ProbeAttempt.Status.TIMEOUT, probe.await().status());
    }

    @Test
    void cancellationDoesNotReleaseOperationOrAcceptItsResult() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch waiting = new CountDownLatch(1);
        AtomicReference<ProbeAttempt.Result<String>> observed = new AtomicReference<>();
        AtomicReference<InterruptedException> interrupted = new AtomicReference<>();
        var probe = ProbeAttempt.start(() -> {
            entered.countDown();
            release.await();
            return "cancelada";
        });
        Thread waiter = null;
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            waiter = Thread.ofPlatform().start(() -> {
                waiting.countDown();
                try {
                    observed.set(probe.await());
                } catch (InterruptedException exception) {
                    interrupted.set(exception);
                }
            });
            assertTrue(waiting.await(2, TimeUnit.SECONDS));
            probe.cancel();
            waiter.join(2000);
            assertFalse(waiter.isAlive());
            assertNull(interrupted.get());
            assertEquals(ProbeAttempt.Status.CANCELLED, observed.get().status());
            assertTrue(probe.isActive());
        } finally {
            release.countDown();
            if (waiter != null) {
                waiter.join(2000);
            }
        }
        waitUntilStopped(probe);
        assertEquals(ProbeAttempt.Status.CANCELLED, probe.await().status());
    }

    @Test
    void reportsFailuresThatOccurAfterCancellation() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var failure = new IllegalStateException("Falha nativa sintética");
        var probe = ProbeAttempt.<String>start(() -> {
            entered.countDown();
            release.await();
            throw failure;
        });
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            probe.cancel();
            assertThrows(IllegalStateException.class, probe::completedFailure);
        } finally {
            release.countDown();
        }
        waitUntilStopped(probe);
        assertSame(failure, probe.completedFailure().orElseThrow());
        assertEquals(ProbeAttempt.Status.CANCELLED, probe.await().status());
    }

    private static void waitUntilStopped(ProbeAttempt<?> probe) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (probe.isActive() && System.nanoTime() - deadline < 0) {
            Thread.sleep(1);
        }
        assertFalse(probe.isActive());
    }
}
