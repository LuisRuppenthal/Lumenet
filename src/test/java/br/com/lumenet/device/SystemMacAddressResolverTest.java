package br.com.lumenet.device;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SystemMacAddressResolverTest {

    @Test
    void matchesExactHostInWindowsAndLinuxArpOutput() {
        assertTrue(SystemMacAddressResolver.isHostEntry(
                "  192.0.2.3  aa-bb-cc-dd-ee-03  dynamic",
                "192.0.2.3"
        ));
        assertTrue(SystemMacAddressResolver.isHostEntry(
                "(192.0.2.3) at aa:bb:cc:dd:ee:03 [ether] on eth0",
                "192.0.2.3"
        ));
        assertFalse(SystemMacAddressResolver.isHostEntry(
                "  192.0.2.30  aa-bb-cc-dd-ee-30  dynamic",
                "192.0.2.3"
        ));
    }
}
