package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class WindowsScanRunnerTest {
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    void capsConcurrentProbesAndReservesAndFinishesTheSiteSearch() throws Exception {
        WindowsScan.Plan plan = plan(80);
        CountDownLatch firstWaveStarted = new CountDownLatch(WindowsScan.MAX_CONCURRENT_PROBES);
        CountDownLatch releaseFirstWave = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maximum = new AtomicInteger();
        AtomicInteger started = new AtomicInteger();
        AtomicInteger reservations = new AtomicInteger();
        AtomicInteger finishes = new AtomicInteger();
        AtomicReference<WindowsScanRunner.Result<String>> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        var reservation = reservation(reservations, finishes);
        Thread runner = Thread.ofPlatform().start(() -> {
            try {
                result.set(WindowsScanRunner.execute(plan, (target, control) -> {
                    int current = active.incrementAndGet();
                    maximum.accumulateAndGet(current, Math::max);
                    int ordinal = started.incrementAndGet();
                    try {
                        if (ordinal <= WindowsScan.MAX_CONCURRENT_PROBES) {
                            firstWaveStarted.countDown();
                            releaseFirstWave.await();
                        }
                        return Optional.of(target.address());
                    } finally {
                        active.decrementAndGet();
                    }
                }, reservation));
            } catch (Throwable exception) {
                failure.set(exception);
            }
        });

        try {
            assertTrue(firstWaveStarted.await(2, TimeUnit.SECONDS));
            assertEquals(WindowsScan.MAX_CONCURRENT_PROBES, maximum.get());
        } finally {
            releaseFirstWave.countDown();
            runner.join(5000);
        }

        assertFalse(runner.isAlive());
        assertNull(failure.get());
        assertTrue(result.get().complete());
        assertEquals(80, result.get().observations().size());
        assertEquals(80, started.get());
        assertEquals(WindowsScan.MAX_CONCURRENT_PROBES, maximum.get());
        assertEquals(1, reservations.get());
        assertEquals(1, finishes.get());
    }

    @Test
    void timeoutReportsIncompleteAndRetainsReservationUntilProbeActuallyStops() throws Exception {
        WindowsScan.Plan plan = plan(1);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean reserved = new AtomicBoolean();
        AtomicReference<UUID> reservedCommand = new AtomicReference<>();
        WindowsScanRunner.SiteReservation reservation = new WindowsScanRunner.SiteReservation() {
            @Override
            public void reserve(UUID siteId, UUID commandId) {
                assertTrue(reserved.compareAndSet(false, true));
                reservedCommand.set(commandId);
            }

            @Override
            public void finish(UUID siteId, UUID commandId) {
                assertEquals(reservedCommand.get(), commandId);
                reserved.set(false);
                finished.countDown();
            }
        };

        try {
            var result = WindowsScanRunner.execute(plan, (target, control) -> {
                entered.countDown();
                release.await();
                return Optional.of("late-result");
            }, reservation);

            assertTrue(entered.await(2, TimeUnit.SECONDS));
            assertFalse(result.complete());
            assertTrue(result.observations().isEmpty());
            assertTrue(result.reason().contains("250 ms"));
            assertTrue(reserved.get());
            assertTrue(finished.getCount() > 0);
        } finally {
            release.countDown();
        }

        assertTrue(finished.await(2, TimeUnit.SECONDS));
        assertFalse(reserved.get());
    }

    @Test
    void cancellationRetainsReservationUntilProbeActuallyStops() throws Exception {
        WindowsScan.Plan plan = plan(1);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        CountDownLatch callerStopped = new CountDownLatch(1);
        AtomicBoolean reserved = new AtomicBoolean();
        AtomicBoolean callerInterrupted = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        WindowsScanRunner.SiteReservation reservation = new WindowsScanRunner.SiteReservation() {
            @Override
            public void reserve(UUID siteId, UUID commandId) {
                assertTrue(reserved.compareAndSet(false, true));
            }

            @Override
            public void finish(UUID siteId, UUID commandId) {
                reserved.set(false);
                finished.countDown();
            }
        };
        Thread caller = Thread.ofPlatform().start(() -> {
            try {
                WindowsScanRunner.execute(plan, (target, control) -> {
                    entered.countDown();
                    release.await();
                    return Optional.empty();
                }, reservation);
            } catch (Throwable exception) {
                failure.set(exception);
                callerInterrupted.set(Thread.currentThread().isInterrupted());
            } finally {
                callerStopped.countDown();
            }
        });

        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            caller.interrupt();
            assertTrue(callerStopped.await(2, TimeUnit.SECONDS));
            assertTrue(failure.get() instanceof InterruptedException);
            assertTrue(callerInterrupted.get());
            assertTrue(reserved.get());
            assertTrue(finished.getCount() > 0);
        } finally {
            release.countDown();
        }

        assertTrue(finished.await(2, TimeUnit.SECONDS));
        assertFalse(reserved.get());
    }

    @Test
    void refusesOversizedPlansAndFinishesReservation() throws Exception {
        WindowsScan.Plan plan = plan(WindowsScan.MAX_ADDRESSES + 1);
        AtomicInteger reservations = new AtomicInteger();
        var result = WindowsScanRunner.execute(plan, (target, control) -> Optional.empty(),
                reservation(reservations, new AtomicInteger()));

        assertFalse(result.complete());
        assertTrue(result.reason().contains("256"));
        assertTrue(result.observations().isEmpty());
        assertEquals(1, reservations.get());
    }

    @Test
    void overallDeadlineStopsNewWorkDiscardsResultsAndKeepsReservationForActiveProbe() throws Exception {
        AtomicLong clock = new AtomicLong();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        AtomicBoolean withinBudgetAfterDeadline = new AtomicBoolean(true);
        AtomicReference<WindowsScanRunner.Result<String>> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        var reservation = new WindowsScanRunner.SiteReservation() {
            public void reserve(UUID siteId, UUID commandId) {}
            public void finish(UUID siteId, UUID commandId) { finished.countDown(); }
        };
        Thread runner = Thread.ofPlatform().start(() -> {
            try {
                result.set(WindowsScanRunner.execute(plan(1), (target, control) -> {
                    started.countDown();
                    release.await();
                    withinBudgetAfterDeadline.set(control.withinBudget());
                    return Optional.of("late-result");
                }, reservation, clock::get));
            } catch (Throwable exception) {
                failure.set(exception);
            }
        });
        try {
            assertTrue(started.await(2, TimeUnit.SECONDS));
            clock.set(WindowsScan.MAX_DURATION.toNanos());
            runner.join(2000);
            assertFalse(runner.isAlive());
            assertNull(failure.get());
            assertFalse(result.get().complete());
            assertTrue(result.get().reason().contains("5 segundos"));
            assertTrue(result.get().observations().isEmpty());
            assertEquals(1, finished.getCount());
        } finally {
            release.countDown();
            runner.join(2000);
        }
        assertTrue(finished.await(2, TimeUnit.SECONDS));
        assertFalse(withinBudgetAfterDeadline.get());
    }

    private static WindowsScan.Plan plan(int count) {
        var command = new WindowsScan.Command(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "192.168.10.0/24", NOW.minusSeconds(1), NOW.plusSeconds(29));
        List<WindowsScan.Target> targets = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            targets.add(new WindowsScan.Target(7, "192.168.10.1", "192.168.10." + i));
        }
        return new WindowsScan.Plan(command, targets, null);
    }

    private static WindowsScanRunner.SiteReservation reservation(AtomicInteger reservations,
                                                                 AtomicInteger finishes) {
        return new WindowsScanRunner.SiteReservation() {
            @Override
            public void reserve(UUID siteId, UUID commandId) {
                reservations.incrementAndGet();
            }

            @Override
            public void finish(UUID siteId, UUID commandId) {
                finishes.incrementAndGet();
            }
        };
    }
}
