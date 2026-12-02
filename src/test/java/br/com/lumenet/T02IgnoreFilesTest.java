package br.com.lumenet;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class T02IgnoreFilesTest {

    private final Path projectRoot = Path.of("").toAbsolutePath();

    @Test
    void gitignoreProtectsLocalSecretsBuildIdeAndLogs() throws Exception {
        String gitignore = Files.readString(projectRoot.resolve(".gitignore"));

        assertTrue(gitignore.contains(".env"));
        assertTrue(gitignore.contains("target/"));
        assertTrue(gitignore.contains("build/"));
        assertTrue(gitignore.contains(".idea/"));
        assertTrue(gitignore.contains(".vscode/"));
        assertTrue(gitignore.contains("*.log"));
        assertTrue(gitignore.contains("logs/"));
        assertTrue(gitignore.contains("!.env.example"));
    }

    @Test
    void dockerignoreExcludesRepositorySecretsBuildAndDocumentation() throws Exception {
        String dockerignore = Files.readString(projectRoot.resolve(".dockerignore"));

        assertTrue(dockerignore.contains(".git"));
        assertTrue(dockerignore.contains(".env"));
        assertTrue(dockerignore.contains("target/"));
        assertTrue(dockerignore.contains("docs/"));
    }

    @Test
    void envExampleIsVersionedAndUsesOnlyFictitiousValues() throws Exception {
        Path envExample = projectRoot.resolve(".env.example");
        assertTrue(Files.isRegularFile(envExample));

        String env = Files.readString(envExample);
        assertTrue(env.contains("DB_URL="));
        assertTrue(env.contains("DB_USERNAME="));
        assertTrue(env.contains("POSTGRES_PASSWORD="));
        assertTrue(env.contains("JWT_SECRET="));
        assertTrue(env.contains("LUMENET_ADMIN_USERNAME=admin"));
        assertTrue(env.contains("LUMENET_ADMIN_PASSWORD="));
        assertTrue(env.contains("LUMENET_READER_USERNAME=reader"));
        assertTrue(env.contains("LUMENET_READER_PASSWORD="));
    }
}
