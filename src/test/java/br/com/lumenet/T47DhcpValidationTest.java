package br.com.lumenet;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class T47DhcpValidationTest {

    private final Path projectRoot = Path.of("").toAbsolutePath();

    @Test
    void documentsDhcpLeaseRenewalAndReceivedAddressConfirmation() throws Exception {
        String section = dhcpSection();

        assertTrue(section.contains("Renove a concessão DHCP no próprio dispositivo"));
        assertTrue(section.contains("Confirme nas"));
        assertTrue(section.contains("qual IP ele recebeu"));
        assertTrue(section.contains("Reiniciar toda a rede não"));
    }

    @Test
    void documentsUpdatingHostOrCreatingDeviceAfterReservation() throws Exception {
        String section = dhcpSection();

        assertTrue(section.contains("`PUT /api/devices/{id}`"));
        assertTrue(section.contains("token `ADMIN`"));
        assertTrue(section.contains("corpo completo do cadastro"));
        assertTrue(section.contains("`POST /api/devices` depois da reserva"));
        assertTrue(section.contains("política de CIDRs autorizados"));
    }

    @Test
    void documentsAuthorizedDnsResolutionAndPostMaintenanceCheck() throws Exception {
        String section = dhcpSection();

        assertTrue(section.contains("`Resolve-DnsName -Name"));
        assertTrue(section.contains("endereços retornados"));
        assertTrue(section.contains("A política do Lumenet também valida a resolução"));
        assertTrue(section.contains("próxima verificação agendada"));
        assertTrue(section.contains("não inicia uma verificação"));
        assertTrue(section.contains("resultado indica sucesso"));
    }

    private String dhcpSection() throws Exception {
        String readme = Files.readString(projectRoot.resolve("README.md"));
        int sectionStart = readme.indexOf("### Manutenção de endereços DHCP");
        assertTrue(sectionStart >= 0);

        int sectionEnd = readme.indexOf("\n### ", sectionStart + 1);
        return sectionEnd < 0
                ? readme.substring(sectionStart)
                : readme.substring(sectionStart, sectionEnd);
    }
}
