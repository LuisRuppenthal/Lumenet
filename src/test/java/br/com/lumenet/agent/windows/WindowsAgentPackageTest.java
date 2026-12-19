package br.com.lumenet.agent.windows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledOnOs(OS.WINDOWS)
class WindowsAgentPackageTest {
    @TempDir
    Path directory;

    @Test
    void buildsStandalonePackageWithAgentEvidenceContract() throws Exception {
        Path log = directory.resolve("build.log");
        ProcessBuilder builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-File",
                Path.of("src", "main", "windows-agent", "Build-Agent.ps1").toAbsolutePath().toString(),
                "-OutputDirectory", directory.toString());
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        Process process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(5, TimeUnit.MINUTES), "Empacotamento do agente não terminou");
            assertEquals(0, process.exitValue(), () -> {
                try {
                    return new String(Files.readAllBytes(log), StandardCharsets.UTF_8);
                } catch (java.io.IOException exception) {
                    return "Não foi possível ler o log do empacotamento: " + exception.getMessage();
                }
            });
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor();
            }
        }
        try (ZipFile archive = new ZipFile(directory.resolve("LumenetAgent.zip").toFile())) {
            var agentJar = archive.stream()
                    .filter(entry -> entry.getName().replace('\\', '/').equals("LumenetAgent/app/agent.jar"))
                    .findFirst().orElseThrow();
            try (var jar = new ZipInputStream(archive.getInputStream(agentJar))) {
                boolean evidenceFound = false;
                boolean serverClassFound = false;
                for (var entry = jar.getNextEntry(); entry != null; entry = jar.getNextEntry()) {
                    if (entry.getName().equals("br/com/lumenet/agent/windows/AgentChannelClient$Evidence.class")) {
                        evidenceFound = true;
                    }
                    if (entry.getName().startsWith("br/com/lumenet/agent/AgentEvidenceEnvelope")) {
                        serverClassFound = true;
                    }
                }
                assertTrue(evidenceFound, "Contrato de evidência do agente ausente do pacote");
                assertFalse(serverClassFound, "Pacote contém contrato de validação do servidor");
            }
            assertNotNull(archive.getEntry("AgentService.exe"));
        }
    }

    @Test
    void verifiesSignatureAndRejectsUntrustedOrUnsafePackages() throws Exception {
        Path certificate = directory.resolve("synthetic.p12");
        Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool.exe");
        run(List.of(keytool.toString(), "-genkeypair", "-alias", "synthetic", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=Synthetic test", "-validity", "2",
                "-ext", "EKU=codeSigning", "-storetype", "PKCS12", "-keystore", certificate.toString(),
                "-storepass", "changeit", "-keypass", "changeit", "-noprompt"));
        run(List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-File",
                Path.of("src", "test", "windows-agent", "PackageVerification.Tests.ps1").toAbsolutePath().toString(),
                "-Directory", directory.toString(), "-CertificatePath", certificate.toString()));
    }

    private static void run(List<String> command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Processo de teste não terminou");
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
