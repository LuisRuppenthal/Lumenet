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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
        NetworkInterface virtual = network("virtual", 7, true, true);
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
        assertTrue(report.interfaces().getFirst().ipv4Candidate());
        assertTrue(report.interfaces().get(1).ipv4Candidate());
        assertTrue(report.limitations().contains(
                WindowsAgentStatus.InventoryLimitation.CONNECTIVITY_AUTHORIZATION_AND_IDENTITY_NOT_VERIFIED));
        assertTrue(report.limitations().contains(WindowsAgentStatus.InventoryLimitation.SNAPSHOT_NOT_ATOMIC));
        assertTrue(report.limitations().contains(
                WindowsAgentStatus.InventoryLimitation.VIRTUAL_FLAG_DOES_NOT_IDENTIFY_ALL_VIRTUAL_ADAPTERS));
        assertThrows(UnsupportedOperationException.class, () -> report.interfaces().clear());
        assertThrows(UnsupportedOperationException.class, () -> report.limitations().clear());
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
        assertEquals(List.of(WindowsNetworkInterfaces.InterfaceLimitation.INACTIVE),
                report.interfaces().get(0).limitations());
        assertEquals(List.of(WindowsNetworkInterfaces.InterfaceLimitation.INDEX_UNAVAILABLE),
                report.interfaces().get(1).limitations());
        assertEquals(List.of(WindowsNetworkInterfaces.InterfaceLimitation.NO_USABLE_IPV4_ADDRESS),
                report.interfaces().get(2).limitations());
        assertFalse(report.interfaces().get(0).ipv4Candidate());
    }

    @Test
    void refreshesStateAndAddressesWithoutChangingPreviousSnapshot() throws Exception {
        NetworkInterface network = network("wifi", 4, true, false);
        when(network.isUp()).thenReturn(true, false);
        List<InterfaceAddress> beforeAddresses = List.of(address("192.0.2.10", 24));
        List<InterfaceAddress> afterAddresses = List.of(address("198.51.100.10", 24));
        when(network.getInterfaceAddresses()).thenReturn(beforeAddresses, afterAddresses);
        var status = new WindowsAgentStatus(
                new WindowsNetworkInterfaces(() -> Collections.enumeration(List.of(network))),
                Clock.systemUTC());

        var before = status.snapshot();
        var after = status.snapshot();

        assertEquals(WindowsAgentStatus.NetworkState.IPV4_CANDIDATE_PRESENT, before.networkState());
        assertEquals("192.0.2.10", before.interfaces().getFirst().ipv4Addresses().getFirst().address());
        assertEquals(WindowsAgentStatus.NetworkState.NO_IPV4_CANDIDATE, after.networkState());
        assertEquals("198.51.100.10", after.interfaces().getFirst().ipv4Addresses().getFirst().address());
        assertEquals(List.of(WindowsNetworkInterfaces.InterfaceLimitation.INACTIVE),
                after.interfaces().getFirst().limitations());
    }

    @Test
    void reportsInterfaceFailureRatherThanReturningPartialOrStaleInventory() throws Exception {
        NetworkInterface available = network("wifi", 4, true, false);
        NetworkInterface unavailable = network("ethernet", 5, true, false);
        SocketException cause = new SocketException("interface removida");
        when(unavailable.isUp()).thenThrow(cause);
        var inventory = new WindowsNetworkInterfaces(
                () -> Collections.enumeration(List.of(available, unavailable)));

        SocketException exception = assertThrows(SocketException.class, inventory::snapshot);

        assertTrue(exception.getMessage().contains("ethernet"));
        assertSame(cause, exception.getCause());
    }

    @Test
    void reportsDeniedEnumerationAndInterfaceAccess() throws Exception {
        SecurityException enumerationFailure = new SecurityException("acesso negado");
        var deniedInventory = new WindowsNetworkInterfaces(() -> {
            throw enumerationFailure;
        });
        SocketException enumerationError = assertThrows(SocketException.class, deniedInventory::snapshot);
        assertSame(enumerationFailure, enumerationError.getCause());

        NetworkInterface network = network("wifi", 4, true, false);
        SecurityException interfaceFailure = new SecurityException("acesso negado");
        when(network.getInterfaceAddresses()).thenThrow(interfaceFailure);
        var inventory = new WindowsNetworkInterfaces(() -> Collections.enumeration(List.of(network)));
        SocketException interfaceError = assertThrows(SocketException.class, inventory::snapshot);
        assertTrue(interfaceError.getMessage().contains("wifi"));
        assertSame(interfaceFailure, interfaceError.getCause());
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
