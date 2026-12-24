package br.com.lumenet.agent.windows;

import java.io.PrintStream;
import java.io.IOException;
import java.net.SocketException;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class WindowsAgentApplication {
    private static final long INVENTORY_INTERVAL_SECONDS = 60;
    private static final long COMMAND_POLL_INTERVAL_SECONDS = 10;

    private WindowsAgentApplication() {
    }

    public static void main(String[] args) {
        CountDownLatch shutdown = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(shutdown::countDown));
        WindowsAgentStatus status = new WindowsAgentStatus();
        String osName = System.getProperty("os.name");
        Communication communication = null;
        if (args.length == 0 && osName != null && osName.startsWith("Windows")) {
            String programFiles = System.getenv("ProgramFiles");
            if (programFiles == null || programFiles.isBlank()) {
                System.err.println("Diretório de instalação do agente indisponível.");
                System.exit(1);
                return;
            }
            try {
                communication = AgentCommunicationConfiguration.load(
                        Path.of(programFiles, "LumenetAgent", "agent.properties"));
            } catch (IOException exception) {
                System.err.println("Falha na configuração de comunicação do agente.");
                System.exit(1);
                return;
            }
        }
        Communication configuredCommunication = communication;
        Thread.ofVirtual().name("agent-local-control").start(
                () -> AgentLocalControl.run(System.in, System.out, System.err, configuredCommunication));
        int exitCode = run(args, osName, status::snapshot,
                () -> shutdown.await(pollIntervalSeconds(configuredCommunication), TimeUnit.SECONDS),
                communication, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, String osName, Inventory inventory, WaitForShutdown wait,
                   PrintStream output, PrintStream error) {
        return run(args, osName, inventory, wait, null, output, error);
    }

    static int run(String[] args, String osName, Inventory inventory, WaitForShutdown wait,
                   Communication communication, PrintStream output, PrintStream error) {
        if (args.length != 0) {
            error.println("O agente não aceita argumentos ou configurações de coleta.");
            return 1;
        }
        if (osName == null || !osName.startsWith("Windows")) {
            error.println("O agente só pode ser executado no Windows.");
            return 1;
        }
        output.println(communication == null
                ? "Iniciando agente sem comunicação com o servidor e sem coleta de evidências."
                : communication.pollScans()
                ? "Iniciando agente com busca IPv4 experimental habilitada."
                : "Iniciando agente com comunicação configurada e sem coleta de evidências.");
        WindowsAgentScanService scans = communication != null && communication.pollScans()
                ? new WindowsAgentScanService(communication.client(), inventory::snapshot) : null;
        try {
            do {
                if (communication == null) {
                    logInventory(inventory.snapshot(), output);
                } else {
                    try {
                        if (!communication.client().report(inventory::snapshot)) {
                            output.println("Agente aguardando pareamento; nenhuma comunicação autenticada.");
                            logInventory(inventory.snapshot(), output);
                        } else {
                            output.println("Inventário enviado; conectividade e identidade não verificadas.");
                            if (scans != null && scans.pollAndExecute()) {
                                output.println("Busca IPv4 processada; candidatos não confirmam identidade.");
                            }
                            if (communication.pollCommands() && communication.client().rejectNextCommand()) {
                                output.println("Comando não executado: coleta indisponível.");
                            }
                        }
                    } catch (SocketException exception) {
                        throw exception;
                    } catch (IOException exception) {
                        error.println("Falha na comunicação segura ou no armazenamento do agente; será feita nova tentativa.");
                        logInventory(inventory.snapshot(), output);
                    }
                }
            } while (!wait.await());
            return 0;
        } catch (SocketException exception) {
            error.println("Falha ao consultar o inventário de interfaces: " + exception.getMessage());
            return 1;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            error.println("Execução do agente interrompida.");
            return 1;
        }
    }

    @FunctionalInterface
    interface Inventory {
        WindowsAgentStatus.Report snapshot() throws SocketException;
    }

    @FunctionalInterface
    interface WaitForShutdown {
        boolean await() throws InterruptedException;
    }

    record Communication(AgentChannelClient client, boolean pollCommands, boolean pollScans) {
        Communication(AgentChannelClient client, boolean pollCommands) {
            this(client, pollCommands, false);
        }
    }

    static long pollIntervalSeconds(Communication communication) {
        return communication != null && (communication.pollCommands() || communication.pollScans())
                ? COMMAND_POLL_INTERVAL_SECONDS : INVENTORY_INTERVAL_SECONDS;
    }

    private static void logInventory(WindowsAgentStatus.Report report, PrintStream output) {
        output.println("Inventário local em " + report.capturedAt() + ": " + report.networkState()
                + ". Conectividade, autorização e identidade não verificadas.");
    }
}
