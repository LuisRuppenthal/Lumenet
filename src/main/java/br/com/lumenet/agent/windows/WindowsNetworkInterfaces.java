package br.com.lumenet.agent.windows;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

public final class WindowsNetworkInterfaces {

    private final InterfaceSource source;

    public WindowsNetworkInterfaces() {
        this(NetworkInterface::getNetworkInterfaces);
    }

    WindowsNetworkInterfaces(InterfaceSource source) {
        this.source = source;
    }

    public List<LocalInterface> snapshot() throws SocketException {
        Enumeration<NetworkInterface> interfaces = source.get();
        if (interfaces == null) {
            throw new SocketException("Não foi possível enumerar as interfaces de rede");
        }

        List<LocalInterface> result = new ArrayList<>();
        while (interfaces.hasMoreElements()) {
            NetworkInterface network = interfaces.nextElement();
            if (network.isLoopback()) {
                continue;
            }
            List<Ipv4Address> addresses = new ArrayList<>();
            for (InterfaceAddress binding : network.getInterfaceAddresses()) {
                InetAddress address = binding.getAddress();
                int prefix = binding.getNetworkPrefixLength();
                if (address instanceof Inet4Address && !address.isAnyLocalAddress()
                        && !address.isLoopbackAddress() && !address.isLinkLocalAddress()
                        && !address.isMulticastAddress() && prefix >= 0 && prefix <= 32) {
                    addresses.add(new Ipv4Address(address.getHostAddress(), prefix));
                }
            }
            result.add(new LocalInterface(network.getName(), network.getDisplayName(),
                    network.getIndex(), network.isUp(), network.isVirtual(), addresses));
        }
        return List.copyOf(result);
    }

    public record LocalInterface(String name, String displayName, int index, boolean up,
                                 boolean virtual, List<Ipv4Address> ipv4Addresses) {
        public LocalInterface {
            ipv4Addresses = List.copyOf(ipv4Addresses);
        }
    }

    public record Ipv4Address(String address, int prefixLength) {
    }

    @FunctionalInterface
    interface InterfaceSource {
        Enumeration<NetworkInterface> get() throws SocketException;
    }
}
