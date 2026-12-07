package br.com.lumenet;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class T45DhcpDocumentationTest {

    private final Path projectRoot = Path.of("").toAbsolutePath();

    @Test
    void readmeDocumentsManufacturerIndependentDhcpMaintenance() throws Exception {
        String readme = Files.readString(projectRoot.resolve("README.md"));
        int sectionStart = readme.indexOf("### Manutenção de endereços DHCP");
        assertTrue(sectionStart >= 0);

        int sectionEnd = readme.indexOf("\n### ", sectionStart + 1);
        String section = sectionEnd < 0
                ? readme.substring(sectionStart)
                : readme.substring(sectionStart, sectionEnd);

        assertTrue(section.contains("apenas um rótulo"));
        assertTrue(section.contains("associada ao MAC"));
        assertTrue(section.contains("sem presumir um modelo de roteador"));
        assertTrue(section.contains("Confirme o MAC"));
        assertTrue(section.contains("concessões DHCP existentes"));
        assertTrue(section.contains("reservas atuais"));
        assertTrue(section.contains("conflitos de endereço"));
        assertTrue(section.contains("CIDR autorizado"));
        assertTrue(section.contains("DNS local"));
        assertTrue(section.contains("Não inclua nem compartilhe credenciais."));
        assertTrue(section.contains("não integra com roteadores"));
        assertTrue(section.contains("não consulta concessões DHCP"));
    }
}
