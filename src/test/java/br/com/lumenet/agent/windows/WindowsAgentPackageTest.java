package br.com.lumenet.agent.windows;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledOnOs(OS.WINDOWS)
class WindowsAgentPackageTest {
    @TempDir
    Path directory;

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
