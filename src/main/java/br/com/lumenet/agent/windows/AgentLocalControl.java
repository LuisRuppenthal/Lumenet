package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class AgentLocalControl {
    private static final int FRAME_LENGTH = 32 + 1 + 43;
    private static final String RESPONSE_PREFIX = "LUMENET-CONTROL:";

    private AgentLocalControl() {
    }

    static void run(InputStream input, PrintStream output, PrintStream error,
                    WindowsAgentApplication.Communication communication) {
        while (!Thread.currentThread().isInterrupted()) {
            byte[] frame;
            try {
                frame = input.readNBytes(FRAME_LENGTH);
            } catch (IOException exception) {
                error.println("Falha no canal interno de controle do agente.");
                return;
            }
            if (frame.length == 0) {
                return;
            }
            if (frame.length != FRAME_LENGTH) {
                Arrays.fill(frame, (byte) 0);
                error.println("Mensagem incompleta no canal interno de controle do agente.");
                return;
            }
            String id = new String(frame, 0, 32, StandardCharsets.US_ASCII);
            String code = new String(frame, 33, 43, StandardCharsets.US_ASCII);
            byte operation = frame[32];
            Arrays.fill(frame, (byte) 0);
            if (!id.matches("[0-9a-f]{32}")) {
                error.println("Mensagem inválida no canal interno de controle do agente.");
                return;
            }
            boolean success = false;
            boolean interrupted = false;
            try {
                if (communication == null) {
                    throw new IOException("Comunicação não configurada");
                }
                if (operation == 1) {
                    communication.client().pair(code);
                } else if (operation == 2) {
                    communication.client().renew(code);
                } else {
                    throw new IllegalArgumentException("Operação inválida");
                }
                success = true;
            } catch (IOException | IllegalArgumentException exception) {
                error.println("Falha no pareamento ou na renovação; consulte a recuperação documentada.");
            } catch (InterruptedException exception) {
                interrupted = true;
                error.println("Operação de vínculo interrompida; consulte a recuperação documentada.");
            } finally {
                output.println(RESPONSE_PREFIX + id + ":" + (success ? "OK" : "FAIL"));
                output.flush();
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
