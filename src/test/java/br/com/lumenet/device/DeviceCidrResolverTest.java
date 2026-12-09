package br.com.lumenet.device;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceCidrResolverTest {

    @Test
    void assignsLiteralAddressesToTheMostSpecificMatchingAuthorizedCidr() {
        AllowedTargetCidrRepository repository =
                mock(AllowedTargetCidrRepository.class);
        when(repository.findAll()).thenReturn(List.of(
                new AllowedTargetCidr("192.0.2.0/24", "ADMIN"),
                new AllowedTargetCidr("192.0.2.0/25", "ADMIN"),
                new AllowedTargetCidr("2001:db8::/32", "ADMIN")
        ));

        Map<String, String> result = new DeviceCidrResolver(repository).resolveCidrs(
                List.of(
                        "192.0.2.10",
                        "192.0.2.200",
                        "2001:db8::10",
                        "router.local",
                        "198.51.100.10"
                )
        );

        assertEquals(Map.of(
                "192.0.2.10", "192.0.2.0/25",
                "192.0.2.200", "192.0.2.0/24",
                "2001:db8::10", "2001:db8::/32"
        ), result);
    }
}
