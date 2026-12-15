package br.com.lumenet.agent.windows.credential;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Armazena uma credencial DPAPI CurrentUser em um diretório previamente protegido.
 * Execute sob a mesma identidade dedicada em todas as operações.
 */
public final class WindowsCredentialStore {
    private static final int MAX_SECRET = 1024;
    private static final int TIMEOUT_SECONDS = 30;
    private static final int TERMINATION_SECONDS = 5;
    private final String directory;

    public WindowsCredentialStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "Diretório obrigatório").toString();
        if (this.directory.getBytes(StandardCharsets.UTF_8).length > 4096) {
            throw new IllegalArgumentException("Diretório inválido");
        }
    }

    /** Substitui atomicamente a credencial; o chamador continua responsável pelo array. */
    public void store(byte[] credential) throws IOException, InterruptedException {
        Objects.requireNonNull(credential, "Credencial obrigatória");
        if (credential.length == 0 || credential.length > MAX_SECRET) {
            throw new IllegalArgumentException("Tamanho de credencial inválido");
        }
        execute(1, credential);
    }

    /** Retorna um novo array que o chamador deve limpar após o uso. */
    public byte[] load() throws IOException, InterruptedException {
        return execute(2, new byte[0]);
    }

    /** Remove o arquivo protegido; não revoga a credencial no servidor. */
    public void delete() throws IOException, InterruptedException {
        execute(3, new byte[0]);
    }

    private byte[] execute(int operation, byte[] input) throws IOException, InterruptedException {
        Operation pending = new Operation(operation, input.clone());
        FutureTask<byte[]> task = new FutureTask<>(pending::run);
        Thread.ofVirtual().start(task);
        try {
            return task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException exception) {
            Cancellation cancellation = pending.cancel();
            task.cancel(true);
            boolean terminated = terminate(cancellation.child()) && !cancellation.launching();
            throw new IOException(terminated ? "Tempo de armazenamento esgotado"
                    : "Tempo esgotado; não foi possível confirmar o encerramento do processo");
        } catch (InterruptedException exception) {
            Cancellation cancellation = pending.cancel();
            task.cancel(true);
            if (!terminate(cancellation.child()) || cancellation.launching()) {
                exception.addSuppressed(new IOException("Não foi possível confirmar o encerramento do processo"));
            }
            throw exception;
        } catch (ExecutionException exception) {
            throw new IOException("Não foi possível acessar a credencial protegida");
        }
    }

    private static boolean terminate(Process process) {
        if (process == null) {
            return true;
        }
        process.destroyForcibly();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TERMINATION_SECONDS);
        boolean interrupted = false;
        try {
            while (process.isAlive()) {
                long remaining = end - System.nanoTime();
                if (remaining <= 0) {
                    return false;
                }
                try {
                    process.waitFor(remaining, TimeUnit.NANOSECONDS);
                } catch (InterruptedException exception) {
                    interrupted = true;
                }
            }
            return true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private record Cancellation(Process child, boolean launching) {}

    private final class Operation {
        private final int operation;
        private final byte[] input;
        private boolean cancelled;
        private boolean launching;
        private Process child;
        private byte[] result;

        private Operation(int operation, byte[] input) {
            this.operation = operation;
            this.input = input;
        }

        private synchronized Cancellation cancel() {
            cancelled = true;
            if (result != null) {
                Arrays.fill(result, (byte) 0);
            }
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TERMINATION_SECONDS);
            boolean interrupted = false;
            try {
                while (launching) {
                    long remaining = end - System.nanoTime();
                    if (remaining <= 0) {
                        break;
                    }
                    try {
                        TimeUnit.NANOSECONDS.timedWait(this, remaining);
                    } catch (InterruptedException exception) {
                        interrupted = true;
                    }
                }
            } finally {
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
            return new Cancellation(child, launching);
        }

        private byte[] run() throws IOException, InterruptedException {
            try {
                byte[] output = runProcess();
                synchronized (this) {
                    if (cancelled) {
                        Arrays.fill(output, (byte) 0);
                        throw new IOException("Operação cancelada");
                    }
                    result = output;
                    return output;
                }
            } finally {
                Arrays.fill(input, (byte) 0);
            }
        }

        private byte[] runProcess() throws IOException, InterruptedException {
            if (!System.getProperty("os.name", "").startsWith("Windows")) {
                throw new IOException("Armazenamento disponível somente no Windows");
            }
            String root = System.getenv("SystemRoot");
            if (root == null || root.isBlank()) {
                throw new IOException("Windows PowerShell indisponível");
            }
            byte[] script;
            try (InputStream resource = WindowsCredentialStore.class.getResourceAsStream("/agent/credential/store.ps1")) {
                if (resource == null) {
                    throw new IOException("Componente de armazenamento indisponível");
                }
                script = resource.readAllBytes();
            }
            String encoded = Base64.getEncoder().encodeToString(
                    new String(script, StandardCharsets.UTF_8).getBytes(StandardCharsets.UTF_16LE));
            Path executable = Path.of(root, "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
            synchronized (this) {
                if (cancelled) {
                    throw new IOException("Operação cancelada");
                }
                launching = true;
            }
            Process process = null;
            try {
                process = new ProcessBuilder(executable.toString(), "-NoLogo", "-NoProfile", "-NonInteractive",
                        "-EncodedCommand", encoded).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            } finally {
                synchronized (this) {
                    launching = false;
                    child = process;
                    notifyAll();
                }
            }
            synchronized (this) {
                if (cancelled) {
                    process.destroyForcibly();
                    throw new IOException("Operação cancelada");
                }
            }
            try {
                byte[] path = directory.getBytes(StandardCharsets.UTF_8);
                try (DataOutputStream out = new DataOutputStream(process.getOutputStream())) {
                    out.writeByte(operation);
                    out.writeInt(Integer.reverseBytes(path.length));
                    out.write(path);
                    out.writeInt(Integer.reverseBytes(input.length));
                    out.write(input);
                }
                process.waitFor();
                if (process.exitValue() != 0) {
                    throw new IOException("Não foi possível acessar a credencial protegida");
                }
                byte[] output = process.getInputStream().readNBytes(MAX_SECRET + 1);
                if ((operation == 2 && (output.length == 0 || output.length > MAX_SECRET))
                        || (operation != 2 && output.length != 0)) {
                    Arrays.fill(output, (byte) 0);
                    throw new IOException("Resposta inválida do armazenamento");
                }
                return output;
            } finally {
                process.destroyForcibly();
            }
        }
    }
}
