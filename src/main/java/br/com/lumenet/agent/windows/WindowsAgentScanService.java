package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import br.com.lumenet.agent.windows.scan.WindowsScan;
import br.com.lumenet.agent.windows.scan.WindowsScanExecutor;
import br.com.lumenet.agent.windows.scan.WindowsScanRunner;

public final class WindowsAgentScanService {
    private final AgentChannelClient channel;
    private final AgentChannelClient.Inventory inventory;
    private final ScanExecution execution;
    private CompletionReservation pending;

    public WindowsAgentScanService(AgentChannelClient channel, WindowsAgentStatus inventory) {
        this(channel, Objects.requireNonNull(inventory)::snapshot);
    }

    WindowsAgentScanService(AgentChannelClient channel, AgentChannelClient.Inventory inventory) {
        this(channel, inventory, new WindowsScanExecutor()::execute);
    }

    WindowsAgentScanService(AgentChannelClient channel, AgentChannelClient.Inventory inventory,
                            ScanExecution execution) {
        this.channel = Objects.requireNonNull(channel);
        this.inventory = Objects.requireNonNull(inventory);
        this.execution = Objects.requireNonNull(execution);
    }

    public synchronized boolean pollAndExecute() throws IOException, InterruptedException {
        if (pending != null) {
            pending.flush();
            if (!pending.finished()) {
                return false;
            }
            pending = null;
        }
        Optional<AgentChannelClient.ScanCommand> pending = channel.claimNextScan();
        if (pending.isEmpty()) {
            return false;
        }
        AgentChannelClient.ScanCommand command = pending.orElseThrow();
        CompletionReservation reservation = new CompletionReservation(command);
        this.pending = reservation;
        WindowsScan.Command scanCommand = new WindowsScan.Command(command.commandId(), command.siteId(),
                command.agentId(), command.targetCidr(), command.issuedAt(), command.expiresAt());
        WindowsAgentStatus.Report report;
        try {
            report = inventory.snapshot();
        } catch (IOException exception) {
            reservation.markNativeStopped();
            reservation.report(false, "Inventário de interfaces indisponível", 0);
            throw exception;
        }
        List<WindowsScan.LocalNetwork> interfaces = report.interfaces().stream()
                .flatMap(network -> network.ipv4Addresses().stream().map(address ->
                        new WindowsScan.LocalNetwork(network.index(), network.up(),
                                address.address(), address.prefixLength())))
                .toList();
        WindowsScanRunner.Result<WindowsScanExecutor.Observation> result;
        try {
            result = execution.execute(scanCommand, List.of(command.targetCidr()), interfaces, reservation);
        } catch (InterruptedException exception) {
            boolean interrupted = Thread.interrupted();
            try {
                reservation.report(false, "Busca interrompida", 0);
            } catch (IOException | InterruptedException reportException) {
                exception.addSuppressed(reportException);
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            throw exception;
        } catch (RuntimeException exception) {
            try {
                reservation.report(false, "Falha durante a busca", 0);
            } catch (IOException | InterruptedException reportException) {
                exception.addSuppressed(reportException);
                if (reportException instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
            throw new IOException("Falha durante a busca IPv4; reserva mantida até o término", exception);
        }
        reservation.report(result.complete(), result.reason(),
                result.complete() ? result.observations().size() : 0);
        return true;
    }

    @FunctionalInterface
    interface ScanExecution {
        WindowsScanRunner.Result<WindowsScanExecutor.Observation> execute(
                WindowsScan.Command command, List<String> allowedCidrs, List<WindowsScan.LocalNetwork> interfaces,
                WindowsScanRunner.SiteReservation reservation) throws InterruptedException;
    }

    private final class CompletionReservation implements WindowsScanRunner.SiteReservation {
        private final AgentChannelClient.ScanCommand command;
        private final AtomicBoolean nativeStopped = new AtomicBoolean();
        private boolean resultReported;
        private boolean finished;
        private Boolean complete;
        private String reason;
        private int candidateCount;

        private CompletionReservation(AgentChannelClient.ScanCommand command) {
            this.command = command;
        }

        @Override
        public void reserve(java.util.UUID siteId, java.util.UUID commandId) {
            if (!command.siteId().equals(siteId) || !command.commandId().equals(commandId)) {
                throw new IllegalStateException("Reserva não corresponde ao comando autenticado");
            }
        }

        @Override
        public void finish(java.util.UUID siteId, java.util.UUID commandId) {
            if (!command.siteId().equals(siteId) || !command.commandId().equals(commandId)) {
                throw new IllegalStateException("Reserva não corresponde ao comando autenticado");
            }
            markNativeStopped();
        }

        private void markNativeStopped() {
            nativeStopped.set(true);
        }

        private void report(boolean complete, String reason, int candidateCount) throws IOException, InterruptedException {
            this.complete = complete;
            this.reason = reason;
            this.candidateCount = candidateCount;
            flush();
        }

        private void flush() throws IOException, InterruptedException {
            if (complete != null && !resultReported) {
                channel.reportScan(command, complete, reason, candidateCount);
                resultReported = true;
            }
            if (resultReported && nativeStopped.get() && !finished) {
                channel.finishScan(command);
                finished = true;
            }
        }

        private boolean finished() {
            return finished;
        }
    }
}
