package br.com.lumenet;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class T46DhcpReservationTest {

    private final Path projectRoot = Path.of("").toAbsolutePath();

    @Test
    void documentsDhcpReservationRequestAndCreationSteps() throws Exception {
        String readme = Files.readString(projectRoot.resolve("README.md"));
        int sectionStart = readme.indexOf("### Manutenção de endereços DHCP");
        assertTrue(sectionStart >= 0);

        int sectionEnd = readme.indexOf("\n### ", sectionStart + 1);
        String section = sectionEnd < 0
                ? readme.substring(sectionStart)
                : readme.substring(sectionStart, sectionEnd);

        assertTrue(section.contains("selecione pelo nome cadastrado no Lumenet"));
        assertTrue(section.contains("Confirme o MAC"));
        assertTrue(section.contains("concessões DHCP existentes"));
        assertTrue(section.contains("reservas atuais"));
        assertTrue(section.contains("conflitos de endereço"));
        assertTrue(section.contains("associe o MAC confirmado a um IP"));
        assertTrue(section.contains("disponível dentro de um CIDR autorizado"));
        assertTrue(section.contains("o rótulo do dispositivo"));
        assertTrue(section.contains("o endereço cadastrado"));
        assertTrue(section.contains("o MAC confirmado"));
        assertTrue(section.contains("IP pretendido"));
        assertTrue(section.contains("o CIDR autorizado"));
        assertTrue(section.contains("Não inclua nem compartilhe credenciais."));
    }
}
