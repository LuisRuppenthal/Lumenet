package br.com.lumenet.agent.windows.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

class NpcapNativeTest {
    private static final Inet4Address LOCAL = ipv4(192, 0, 2, 1);
    private static final Inet4Address OTHER = ipv4(192, 0, 2, 2);

    @Test
    void selectsOnlyAnUnambiguousAdapterForTheLocalAddress() throws IOException {
        var first = new NpcapNative.Adapter("interface-1", List.of(LOCAL));
        var second = new NpcapNative.Adapter("interface-2", List.of(OTHER));
        assertEquals(first, NpcapNative.selectAdapter(List.of(first, second), LOCAL));
        assertThrows(IOException.class, () -> NpcapNative.selectAdapter(List.of(second), LOCAL));
        assertThrows(IOException.class, () -> NpcapNative.selectAdapter(
                List.of(first, new NpcapNative.Adapter("interface-3", List.of(LOCAL))), LOCAL));
    }

    @Test
    void copiesNativePacketBytesAndRejectsInvalidTimestamps() {
        byte[] source = {1, 2};
        var frame = new NpcapNative.CapturedFrame(source, 1, 999_999);
        source[0] = 3;
        byte[] read = frame.bytes();
        assertEquals(1, read[0]);
        read[1] = 4;
        assertEquals(2, frame.bytes()[1]);
        assertThrows(IllegalArgumentException.class, () -> new NpcapNative.CapturedFrame(source, 1, 1_000_000));
    }

    @Test
    @EnabledIfSystemProperty(named = "lumenet.test.npcap", matches = "true")
    void enumeratesInstalledNpcapAdaptersWithoutCapturingPackets() throws Exception {
        var nativeApi = NpcapNative.load();
        var adapters = nativeApi.adapters();
        assertFalse(adapters.isEmpty());
        var localAddresses = NetworkInterface.networkInterfaces()
                .flatMap(NetworkInterface::inetAddresses)
                .filter(Inet4Address.class::isInstance)
                .map(Inet4Address.class::cast)
                .toList();
        assertTrue(adapters.stream().flatMap(adapter -> adapter.addresses().stream())
                .anyMatch(localAddresses::contains));
        String configuredAddress = System.getProperty("lumenet.test.npcap.ip");
        NpcapNative.Adapter local;
        if (configuredAddress == null) {
            local = adapters.stream().filter(adapter -> adapter.addresses().stream().anyMatch(localAddresses::contains))
                    .findFirst().orElseThrow();
        } else {
            if (!configuredAddress.matches("[0-9]+(\\.[0-9]+){3}")) {
                throw new IllegalArgumentException("IPv4 de teste inválido");
            }
            InetAddress address = InetAddress.getByName(configuredAddress);
            assertTrue(address instanceof Inet4Address);
            assertTrue(localAddresses.contains(address));
            local = NpcapNative.selectAdapter(adapters, (Inet4Address) address);
        }
        var types = nativeApi.timestampTypes(local);
        assertFalse(types.isEmpty());
        System.out.println("Tipos de timestamp Npcap: " + types);
        nativeApi.validateConfiguration(local);
    }

    private static Inet4Address ipv4(int a, int b, int c, int d) {
        try {
            return (Inet4Address) InetAddress.getByAddress(new byte[]{(byte) a, (byte) b, (byte) c, (byte) d});
        } catch (java.net.UnknownHostException exception) {
            throw new AssertionError(exception);
        }
    }
}
