package br.com.lumenet.agent.windows;

import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WindowsNetworkInterfacesTest {

    @Test
    void reportsPhysicalAndVirtualInterfacesWithoutTreatingThemAsProofOfReachability() throws Exception {
        NetworkInterface physical = network("wifi", 4, true, false);
        NetworkInterface virtual = network("docker", 7, false, true);
        NetworkInterface loopback = network("loopback", 1, true, false);
        when(loopback.isLoopback()).thenReturn(true);
        List<InterfaceAddress> physicalAddresses = List.of(
                address("192.0.2.10", 24), address("169.254.1.2", 16),
                address("2001:db8::1", 64));
        List<InterfaceAddress> virtualAddresses = List.of(address("198.51.100.1", 24));
        when(physical.getInterfaceAddresses()).thenReturn(physicalAddresses);
        when(virtual.getInterfaceAddresses()).thenReturn(virtualAddresses);

        var inventory = new WindowsNetworkInterfaces(
                () -> Collections.enumeration(List.of(physical, virtual, loopback)));

        assertEquals(List.of(
                new WindowsNetworkInterfaces.LocalInterface("wifi", "wifi", 4, true, false,
                        List.of(new WindowsNetworkInterfaces.Ipv4Address("192.0.2.10", 24))),
                new WindowsNetworkInterfaces.LocalInterface("docker", "docker", 7, false, true,
                        List.of(new WindowsNetworkInterfaces.Ipv4Address("198.51.100.1", 24)))
        ), inventory.snapshot());
    }

    @Test
    void reportsEnumerationFailureInsteadOfPretendingThereAreNoInterfaces() {
        var inventory = new WindowsNetworkInterfaces(() -> null);

        assertThrows(SocketException.class, inventory::snapshot);
    }

    @Test
    void reportsLocalIpv4CandidateWithoutClaimingConnectivity() throws Exception {
        NetworkInterface physical = network("ethernet", 4, true, false);
        NetworkInterface virtual = network("virtual", 7, false, true);
        List<InterfaceAddress> physicalAddresses = List.of(address("192.0.2.10", 24));
        List<InterfaceAddress> virtualAddresses = List.of(address("198.51.100.1", 24));
        when(physical.getInterfaceAddresses()).thenReturn(physicalAddresses);
        when(virtual.getInterfaceAddresses()).thenReturn(virtualAddresses);
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        var inventory = new WindowsNetworkInterfaces(
                () -> Collections.enumeration(List.of(physical, virtual)));
        var status = new WindowsAgentStatus(inventory, Clock.fixed(now, ZoneOffset.UTC));

        var report = status.snapshot();

        assertEquals(now, report.capturedAt());
        assertEquals(WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, report.networkState());
        assertEquals(2, report.interfaces().size());
        assertEquals("192.0.2.10", report.interfaces().getFirst().ipv4Addresses().getFirst().address());
        assertThrows(UnsupportedOperationException.class, () -> report.interfaces().clear());
    }

    @Test
    void reportsNoCandidateForDownUnindexedOrLinkLocalInterfaces() throws Exception {
        NetworkInterface down = network("down", 4, false, false);
        NetworkInterface unindexed = network("unindexed", 0, true, true);
        NetworkInterface linkLocal = network("link-local", 8, true, false);
        List<InterfaceAddress> downAddresses = List.of(address("192.0.2.10", 24));
        List<InterfaceAddress> unindexedAddresses = List.of(address("198.51.100.1", 24));
        List<InterfaceAddress> linkLocalAddresses = List.of(address("169.254.1.1", 16));
        when(down.getInterfaceAddresses()).thenReturn(downAddresses);
        when(unindexed.getInterfaceAddresses()).thenReturn(unindexedAddresses);
        when(linkLocal.getInterfaceAddresses()).thenReturn(linkLocalAddresses);
        var status = new WindowsAgentStatus(
                new WindowsNetworkInterfaces(() -> Collections.enumeration(List.of(down, unindexed, linkLocal))),
                Clock.systemUTC());

        var report = status.snapshot();

        assertEquals(WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, report.networkState());
        assertEquals(3, report.interfaces().size());
    }

    @Test
    void statusPropagatesInventoryFailures() {
        var status = new WindowsAgentStatus(new WindowsNetworkInterfaces(() -> null), Clock.systemUTC());

        assertThrows(SocketException.class, status::snapshot);
    }

    private static NetworkInterface network(String name, int index, boolean up, boolean virtual)
            throws SocketException {
        NetworkInterface network = mock(NetworkInterface.class);
        when(network.getName()).thenReturn(name);
        when(network.getDisplayName()).thenReturn(name);
        when(network.getIndex()).thenReturn(index);
        when(network.isUp()).thenReturn(up);
        when(network.isVirtual()).thenReturn(virtual);
        return network;
    }

    private static InterfaceAddress address(String host, int prefix) throws Exception {
        InterfaceAddress address = mock(InterfaceAddress.class);
        when(address.getAddress()).thenReturn(InetAddress.getByName(host));
        when(address.getNetworkPrefixLength()).thenReturn((short) prefix);
        return address;
    }
}
