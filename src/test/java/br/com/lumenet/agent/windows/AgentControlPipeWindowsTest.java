package br.com.lumenet.agent.windows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledOnOs(OS.WINDOWS)
class AgentControlPipeWindowsTest {
    @TempDir Path directory;

    @Test
    void pipeAuthenticatesClientsRejectsInvalidFramesAndPreexistingServers() throws Exception {
        Path csc = Path.of(System.getenv("WINDIR"), "Microsoft.NET", "Framework64", "v4.0.30319", "csc.exe");
        Path executable = directory.resolve("pipe-tests.exe");
        run(List.of(csc.toString(), "/nologo", "/target:exe", "/main:AgentControlPipeTests",
                "/codepage:65001", "/out:" + executable,
                Path.of("src", "main", "windows-agent", "AgentControlPipe.cs").toAbsolutePath().toString(),
                Path.of("src", "main", "windows-agent", "AgentControlClient.cs").toAbsolutePath().toString(),
                Path.of("src", "main", "windows-agent", "AgentControlBridge.cs").toAbsolutePath().toString(),
                Path.of("src", "main", "windows-agent", "AgentPrivateDirectory.cs").toAbsolutePath().toString(),
                Path.of("src", "test", "windows-agent", "AgentControlPipe.Tests.cs").toAbsolutePath().toString()));
        String classpath = Stream.of(AgentLocalControlHarness.class, AgentLocalControl.class, JsonProperty.class,
                        JsonParser.class, ObjectMapper.class, JavaTimeModule.class)
                .map(type -> {
                    try {
                        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
                    } catch (java.net.URISyntaxException exception) {
                        throw new IllegalStateException(exception);
                    }
                }).distinct().collect(Collectors.joining(java.io.File.pathSeparator));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        run(List.of(executable.toString(), directory.toString(), java.toString(), classpath));
    }

    private static void run(List<String> command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(90, TimeUnit.SECONDS), "Teste do pipe não terminou");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }
}
