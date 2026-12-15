package br.com.lumenet.agent.windows.credential;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WindowsCredentialStoreTest {
    private Path directory;

    @BeforeEach
    void setUp() throws IOException {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        Path base = Path.of("target", "credential-tests").toAbsolutePath();
        Files.createDirectories(base);
        directory = Files.createDirectory(base.resolve(UUID.randomUUID().toString()));
        var view = Files.getFileAttributeView(directory, AclFileAttributeView.class);
        var owner = view.getOwner();
        view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(owner)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build()));
    }

    @AfterEach
    void tearDown() throws IOException {
        if (directory != null && Files.exists(directory)) {
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(path);
                }
            }
        }
    }

    @Test
    void protectsReplacesAndDeletesSyntheticCredentials() throws Exception {
        var store = new WindowsCredentialStore(directory);
        byte[] first = "synthetic-credential-first".getBytes(StandardCharsets.UTF_8);
        byte[] second = "synthetic-credential-second".getBytes(StandardCharsets.UTF_8);
        store.store(first);
        assertArrayEquals(first, store.load());
        byte[] protectedBytes = Files.readAllBytes(directory.resolve("credential.bin"));
        assertFalse(new String(protectedBytes, StandardCharsets.ISO_8859_1).contains("synthetic-credential-first"));
        store.store(second);
        assertArrayEquals(second, store.load());
        assertFalse(Arrays.equals(protectedBytes, Files.readAllBytes(directory.resolve("credential.bin"))));
        store.delete();
        assertThrows(IOException.class, store::load);
    }

    @Test
    void refusesInheritedDirectoryAclAndInvalidCredentials() throws Exception {
        Path unprotected = Files.createDirectory(directory.resolve("unprotected"));
        var store = new WindowsCredentialStore(unprotected);
        assertThrows(IOException.class, () -> store.store(new byte[] {1}));
        assertFalse(Files.exists(unprotected.resolve("credential.bin")));
        assertThrows(IllegalArgumentException.class, () -> store.store(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> store.store(new byte[1025]));
    }

    @Test
    void refusesTraversalAndTamperedCiphertext() throws Exception {
        var traversal = new WindowsCredentialStore(directory.resolve("..").resolve(directory.getFileName()));
        assertThrows(IOException.class, () -> traversal.store(new byte[] {1}));
        var store = new WindowsCredentialStore(directory);
        store.store(new byte[] {1, 2, 3});
        Files.write(directory.resolve("credential.bin"), new byte[] {1, 2, 3});
        assertThrows(IOException.class, store::load);
    }

    @Test
    void refusesJunctionInDirectoryPath() throws Exception {
        Path real = Files.createDirectory(directory.resolve("real"));
        Path junction = directory.resolve("junction");
        Process process = new ProcessBuilder("cmd.exe", "/c", "mklink", "/J",
                junction.toString(), real.toString()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        assertEquals(0, process.waitFor());
        try {
            assertThrows(IOException.class, () -> new WindowsCredentialStore(junction).store(new byte[] {1}));
            assertFalse(Files.exists(real.resolve("credential.bin")));
        } finally {
            Files.delete(junction);
        }
    }

    @Test
    void refusesCredentialWithUnexpectedAcl() throws Exception {
        var store = new WindowsCredentialStore(directory);
        store.store(new byte[] {1});
        Path file = directory.resolve("credential.bin");
        var view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        var original = view.getAcl();
        var restricted = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(AclEntryPermission.READ_DATA, AclEntryPermission.READ_ACL,
                        AclEntryPermission.WRITE_ACL, AclEntryPermission.DELETE).build();
        view.setAcl(List.of(restricted));
        try {
            assertThrows(IOException.class, store::load);
            assertThrows(IOException.class, () -> store.store(new byte[] {2}));
        } finally {
            view.setAcl(original);
        }
        assertArrayEquals(new byte[] {1}, store.load());
    }
}
