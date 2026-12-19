package br.com.lumenet.agent.windows.scan;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * Controla apenas a espera por uma operação. Cancelar a espera não interrompe
 * nem comprova o término de uma chamada nativa em andamento.
 * A operação só pode retornar após a confirmação do término nativo; o chamador
 * deve consultar falhas após o término, mesmo quando a espera expirou.
 */
final class ProbeAttempt<T> {
    private static final long BUDGET_NANOS = Duration.ofMillis(250).toNanos();

    private final long startedAt;
    private final CountDownLatch wake = new CountDownLatch(1);
    private final FutureTask<T> operation;
    private boolean cancelled;

    private ProbeAttempt(Work<T> action) {
        startedAt = System.nanoTime();
        operation = new FutureTask<>(() ->
                Objects.requireNonNull(action.run(this::withinBudget), "Resultado da sonda ausente")) {
            @Override
            protected void done() {
                wake.countDown();
            }
        };
        Thread.ofPlatform().name("lumenet-probe").start(operation);
    }

    static <T> ProbeAttempt<T> start(Callable<T> action) {
        Objects.requireNonNull(action);
        return new ProbeAttempt<>(control -> action.call());
    }

    static <T> ProbeAttempt<T> start(Work<T> action) {
        return new ProbeAttempt<>(Objects.requireNonNull(action));
    }

    private synchronized boolean withinBudget() {
        return !cancelled && System.nanoTime() - startedAt < BUDGET_NANOS;
    }

    synchronized void cancel() {
        cancelled = true;
        wake.countDown();
    }

    boolean isActive() {
        return !operation.isDone();
    }

    boolean isWithinBudget() {
        return System.nanoTime() - startedAt < BUDGET_NANOS;
    }

    Optional<Throwable> completedFailure() throws InterruptedException {
        if (isActive()) {
            throw new IllegalStateException("A operação da sonda ainda está ativa");
        }
        try {
            operation.get();
            return Optional.empty();
        } catch (ExecutionException exception) {
            return Optional.of(exception.getCause());
        }
    }

    Result<T> await() throws InterruptedException {
        synchronized (this) {
            if (cancelled) {
                return new Result<>(Status.CANCELLED, null, null);
            }
        }
        long remaining = BUDGET_NANOS - (System.nanoTime() - startedAt);
        if (remaining <= 0) {
            return timeout();
        }
        try {
            if (!wake.await(remaining, TimeUnit.NANOSECONDS)) {
                return timeout();
            }
            synchronized (this) {
                if (cancelled) {
                    return new Result<>(Status.CANCELLED, null, null);
                }
            }
            T value = operation.get();
            return resultAfterWait(value, null);
        } catch (ExecutionException exception) {
            return resultAfterWait(null, exception.getCause());
        } catch (InterruptedException exception) {
            cancel();
            throw exception;
        }
    }

    private synchronized Result<T> timeout() {
        return new Result<>(cancelled ? Status.CANCELLED : Status.TIMEOUT, null, null);
    }

    private synchronized Result<T> resultAfterWait(T value, Throwable error) {
        if (cancelled) {
            return new Result<>(Status.CANCELLED, null, null);
        }
        if (System.nanoTime() - startedAt >= BUDGET_NANOS || !operation.isDone()) {
            return new Result<>(Status.TIMEOUT, null, null);
        }
        if (error != null) {
            return new Result<>(Status.ERROR, null, error);
        }
        return new Result<>(Status.COMPLETED, value, null);
    }

    enum Status {
        COMPLETED, TIMEOUT, CANCELLED, ERROR
    }

    @FunctionalInterface
    interface Work<T> {
        T run(Control control) throws Exception;
    }

    @FunctionalInterface
    interface Control {
        boolean withinBudget();
    }

    record Result<T>(Status status, T value, Throwable error) {
    }
}
