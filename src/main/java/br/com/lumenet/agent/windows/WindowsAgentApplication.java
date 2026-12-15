package br.com.lumenet.agent.windows;

import java.io.PrintStream;
import java.net.SocketException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class WindowsAgentApplication {
    private static final long INVENTORY_INTERVAL_SECONDS = 60;

    private WindowsAgentApplication() {
    }

    public static void main(String[] args) {
        CountDownLatch shutdown = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(shutdown::countDown));
        WindowsAgentStatus status = new WindowsAgentStatus();
        int exitCode = run(args, System.getProperty("os.name"), status::snapshot,
                () -> shutdown.await(INVENTORY_INTERVAL_SECONDS, TimeUnit.SECONDS),
                System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, String osName, Inventory inventory, WaitForShutdown wait,
                   PrintStream output, PrintStream error) {
        if (args.length != 0) {
            error.println("O agente não aceita argumentos ou configurações de coleta.");
            return 1;
        }
        if (osName == null || !osName.startsWith("Windows")) {
            error.println("O agente só pode ser executado no Windows.");
            return 1;
        }
        output.println("Iniciando agente sem comunicação com o servidor e sem coleta de evidências.");
        try {
            do {
                WindowsAgentStatus.Report report = inventory.snapshot();
                output.println("Inventário local em " + report.capturedAt() + ": " + report.networkState()
                        + ". Conectividade, autorização e identidade não verificadas.");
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
}
