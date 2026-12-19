package br.com.lumenet.agent.windows.scan;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Executes a prepared scan with bounded native work. Authorization and current
 * interface/policy validation remain the caller's responsibility.
 */
public final class WindowsScanRunner {
    private static final Logger LOGGER = Logger.getLogger(WindowsScanRunner.class.getName());
    private static final Duration POLL_INTERVAL = Duration.ofMillis(1);

    private WindowsScanRunner() {
    }

    public static <T> Result<T> execute(WindowsScan.Plan plan, Probe<T> probe,
                                        SiteReservation reservation) throws InterruptedException {
        return execute(plan, probe, reservation, System::nanoTime);
    }

    static <T> Result<T> execute(WindowsScan.Plan plan, Probe<T> probe,
                                 SiteReservation reservation, LongSupplier clock) throws InterruptedException {
        Objects.requireNonNull(plan);
        Objects.requireNonNull(probe);
        Objects.requireNonNull(reservation);
        Objects.requireNonNull(clock);
        UUID siteId = plan.command().siteId();
        UUID commandId = plan.command().commandId();
        reservation.reserve(siteId, commandId);
        if (plan.reason() != null) {
            reservation.finish(siteId, commandId);
            return incomplete(plan.reason());
        }
        if (plan.targets().isEmpty()) {
            reservation.finish(siteId, commandId);
            return incomplete("Busca incompleta: nenhum alvo local autorizado");
        }
        if (plan.targets().size() > WindowsScan.MAX_ADDRESSES) {
            reservation.finish(siteId, commandId);
            return incomplete("Busca incompleta: excede 256 endereços");
        }

        long deadline = clock.getAsLong() + WindowsScan.MAX_DURATION.toNanos();
        Iterator<WindowsScan.Target> targets = plan.targets().iterator();
        List<ProbeAttempt<Optional<T>>> active = new ArrayList<>();
        List<T> observations = new ArrayList<>();
        String failure = null;
        try {
            while (failure == null && (targets.hasNext() || !active.isEmpty())) {
                while (failure == null && targets.hasNext()
                        && active.size() < WindowsScan.MAX_CONCURRENT_PROBES
                        && clock.getAsLong() - deadline < 0) {
                    WindowsScan.Target target = targets.next();
                    active.add(ProbeAttempt.start(control -> probe.run(target,
                            () -> control.withinBudget() && clock.getAsLong() - deadline < 0)));
                }

                for (Iterator<ProbeAttempt<Optional<T>>> iterator = active.iterator(); iterator.hasNext();) {
                    ProbeAttempt<Optional<T>> attempt = iterator.next();
                    if (attempt.isActive()) {
                        if (!attempt.isWithinBudget()) {
                            attempt.cancel();
                            failure = "Busca incompleta: uma sonda excedeu 250 ms";
                            break;
                        }
                        continue;
                    }

                    ProbeAttempt.Result<Optional<T>> result = attempt.await();
                    iterator.remove();
                    if (result.status() != ProbeAttempt.Status.COMPLETED) {
                        if (result.error() != null) {
                            LOGGER.log(Level.WARNING, "Falha em sonda IPv4", result.error());
                        }
                        failure = "Busca incompleta: falha ou timeout durante a sonda";
                        break;
                    }
                    result.value().ifPresent(observations::add);
                }

                if (failure == null && clock.getAsLong() - deadline >= 0) {
                    failure = "Busca incompleta: excedeu 5 segundos";
                }
                if (failure == null && (targets.hasNext() || !active.isEmpty())) {
                    Thread.sleep(POLL_INTERVAL.toMillis());
                }
            }
        } catch (InterruptedException exception) {
            cancel(active);
            releaseAfterCompletion(active, reservation, siteId, commandId);
            Thread.currentThread().interrupt();
            throw exception;
        } catch (RuntimeException | Error exception) {
            cancel(active);
            releaseAfterCompletion(active, reservation, siteId, commandId);
            throw exception;
        }

        if (failure != null) {
            cancel(active);
        }
        if (active.isEmpty()) {
            reservation.finish(siteId, commandId);
        } else {
            releaseAfterCompletion(active, reservation, siteId, commandId);
        }
        if (failure == null && clock.getAsLong() - deadline >= 0) {
            failure = "Busca incompleta: excedeu 5 segundos";
        }
        return failure == null
                ? new Result<>(true, null, observations)
                : incomplete(failure);
    }

    private static void cancel(List<? extends ProbeAttempt<?>> attempts) {
        attempts.forEach(ProbeAttempt::cancel);
    }

    private static void releaseAfterCompletion(List<? extends ProbeAttempt<?>> attempts,
                                               SiteReservation reservation, UUID siteId, UUID commandId) {
        if (attempts.isEmpty()) {
            reservation.finish(siteId, commandId);
            return;
        }
        List<? extends ProbeAttempt<?>> pending = List.copyOf(attempts);
        Thread.ofPlatform().daemon().name("lumenet-scan-completion").start(() -> {
            boolean interrupted = false;
            while (pending.stream().anyMatch(ProbeAttempt::isActive)) {
                try {
                    Thread.sleep(POLL_INTERVAL.toMillis());
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            for (ProbeAttempt<?> attempt : pending) {
                try {
                    attempt.completedFailure().ifPresent(error ->
                            LOGGER.log(Level.WARNING, "Falha tardia em sonda IPv4", error));
                } catch (InterruptedException exception) {
                    interrupted = true;
                    LOGGER.log(Level.WARNING, "Não foi possível consultar a falha tardia da sonda", exception);
                }
            }
            try {
                reservation.finish(siteId, commandId);
            } catch (RuntimeException exception) {
                LOGGER.log(Level.SEVERE, "Não foi possível liberar a reserva da busca IPv4 concluída", exception);
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static <T> Result<T> incomplete(String reason) {
        return new Result<>(false, reason, List.of());
    }

    @FunctionalInterface
    public interface Probe<T> {
        Optional<T> run(WindowsScan.Target target, ProbeControl control) throws Exception;
    }

    @FunctionalInterface
    public interface ProbeControl {
        boolean withinBudget();
    }

    public interface SiteReservation {
        /** Back the reservation with persistent per-site coordination. */
        void reserve(UUID siteId, UUID commandId);

        /** Release only after every native probe has actually stopped. */
        void finish(UUID siteId, UUID commandId);
    }

    public record Result<T>(boolean complete, String reason, List<T> observations) {
        public Result {
            observations = List.copyOf(observations);
        }
    }
}
