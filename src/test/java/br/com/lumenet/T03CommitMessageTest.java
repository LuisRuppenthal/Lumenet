package br.com.lumenet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T03CommitMessageTest {

    private final Path projectRoot = Path.of("").toAbsolutePath();
    private final Path commitMsgScript = projectRoot.resolve(".githooks/commit-msg");

    @Test
    void acceptsOneValidCommitMessage() throws Exception {
        String message = """
                implementado modelo de mensagens de commit

                - Adiciona modelo .gitmessage
                - Valida mensagens pelo hook commit-msg

                """;

        assertEquals(0, runCommitMsg(message));
    }

    @Test
    void rejectsFourInvalidCommitMessages() throws Exception {
        List<String> invalidMessages = List.of(
                """
                Implementado modelo de mensagens de commit

                - Adiciona modelo .gitmessage
                """,
                """
                implementado modelo de mensagens de commit
                - Adiciona modelo .gitmessage
                """,
                """
                implementado modelo de mensagens de commit

                - adiciona modelo .gitmessage
                """,
                """
                implementado modelo de mensagens de commit.

                - Adiciona modelo .gitmessage
                """
        );

        for (String message : invalidMessages) {
            assertTrue(runCommitMsg(message) != 0, "Mensagem inválida foi aceita");
        }
    }

    @Test
    void rejectsInvalidMessagesWhenBashNocaseMatchIsEnabled() throws Exception {
        Path bashEnv = Files.createTempFile("lumenet-bash-env-", ".sh");
        Files.writeString(bashEnv, "shopt -s nocasematch\n", StandardCharsets.UTF_8);
        String invalidMessage = """
                Implementado modelo de mensagens de commit

                - Adiciona modelo .gitmessage
                """;

        try {
            assertTrue(runCommitMsg(invalidMessage, bashEnv) != 0,
                    "Mensagem inválida foi aceita com nocasematch ativo");
        } finally {
            Files.deleteIfExists(bashEnv);
        }
    }

    private int runCommitMsg(String message) throws Exception {
        return runCommitMsg(message, null);
    }

    private int runCommitMsg(String message, Path bashEnv) throws Exception {
        assertTrue(Files.isRegularFile(commitMsgScript), "Hook commit-msg não encontrado");

        Path messageFile = Files.createTempFile("lumenet-commit-msg-", ".txt");
        Files.writeString(messageFile, message, StandardCharsets.UTF_8);

        String bash = findBash();
        ProcessBuilder processBuilder = new ProcessBuilder(
                bash, commitMsgScript.toString(), messageFile.toString()
        ).redirectErrorStream(true);
        if (bashEnv != null) {
            processBuilder.environment().put("BASH_ENV", bashEnv.toString());
        }
        Process process = processBuilder.start();
        int exitCode = process.waitFor();

        Files.deleteIfExists(messageFile);
        return exitCode;
    }

    private String findBash() {
        String programFiles = System.getenv("ProgramFiles");
        if (programFiles != null) {
            Path gitBash = Path.of(programFiles, "Git", "bin", "bash.exe");
            if (Files.isRegularFile(gitBash)) {
                return gitBash.toString();
            }
        }

        return "bash";
    }
}
