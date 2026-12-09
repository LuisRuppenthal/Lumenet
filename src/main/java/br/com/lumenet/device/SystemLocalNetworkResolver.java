package br.com.lumenet.device;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

public class SystemLocalNetworkResolver implements LocalNetworkResolver {

    @Override
    public List<CidrRange> resolve() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return List.of();
            }

            List<CidrRange> networks = new ArrayList<>();
            while (interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                if (!networkInterface.isUp() || networkInterface.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress interfaceAddress : networkInterface.getInterfaceAddresses()) {
                    InetAddress address = interfaceAddress.getAddress();
                    if (!(address instanceof Inet4Address)
                            || address.isAnyLocalAddress()
                            || address.isLoopbackAddress()
                            || address.isLinkLocalAddress()
                            || address.isMulticastAddress()) {
                        continue;
                    }
                    int prefixLength = Short.toUnsignedInt(
                            interfaceAddress.getNetworkPrefixLength()
                    );
                    CidrRange network = CidrRange.parseLiteral(
                            address.getHostAddress() + "/" + prefixLength
                    );
                    if (network != null) {
                        networks.add(network);
                    }
                }
            }
            return List.copyOf(networks);
        } catch (SocketException exception) {
            throw new DeviceDiscoveryException(
                    "Não foi possível determinar as redes IPv4 locais do Lumenet"
            );
        }
    }
}

@FunctionalInterface
interface LocalNetworkResolver {

    List<CidrRange> resolve();
}
