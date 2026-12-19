package br.com.lumenet.agent.windows.scan;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicReference;

public final class WindowsScanExecutor {
    public WindowsScanRunner.Result<Observation> execute(
            WindowsScan.Command command, List<String> allowedCidrs, List<WindowsScan.LocalNetwork> interfaces,
            WindowsScanRunner.SiteReservation reservation) throws InterruptedException {
        Objects.requireNonNull(command);
        Objects.requireNonNull(allowedCidrs);
        Objects.requireNonNull(interfaces);
        Objects.requireNonNull(reservation);
        WindowsScan.Plan plan = WindowsScan.plan(command, allowedCidrs, interfaces, Instant.now());
        AtomicReference<NpcapNative> nativeApi = new AtomicReference<>();
        ConcurrentMap<String, NpcapNative.Adapter> adapters = new ConcurrentHashMap<>();
        return WindowsScanRunner.execute(plan, (target, control) -> {
            if (!control.withinBudget()) {
                return Optional.empty();
            }
            WindowsScan.LocalNetwork plannedInterface = interfaces.stream()
                    .filter(item -> item.interfaceIndex() == target.interfaceIndex()
                            && item.address().equals(target.sourceAddress()))
                    .findFirst().orElseThrow(() -> new IOException("Interface local deixou de ser elegível"));
            Inet4Address source = ipv4(target.sourceAddress());
            Inet4Address destination = ipv4(target.address());
            NetworkInterface current = NetworkInterface.getByIndex(target.interfaceIndex());
            if (!isCurrent(current, plannedInterface, source)) {
                throw new IOException("Interface local mudou antes da sonda");
            }
            byte[] hardware = current.getHardwareAddress();
            if (hardware == null || hardware.length != 6) {
                throw new IOException("Interface local sem endereço Ethernet válido");
            }

            NpcapNative api = nativeApi.get();
            if (api == null) {
                api = NpcapNative.load();
                if (!nativeApi.compareAndSet(null, api)) {
                    api = nativeApi.get();
                }
            }
            NpcapNative selectedApi = api;
            try {
                NpcapNative.Adapter adapter = adapters.computeIfAbsent(target.sourceAddress(), address -> {
                    try {
                        return NpcapNative.selectAdapter(selectedApi.adapters(), source);
                    } catch (IOException exception) {
                        throw new AdapterSelectionException(exception);
                    }
                });
                Optional<NpcapProbe.Candidate> candidate = NpcapProbe.observe(
                        () -> selectedApi.open(adapter, destination), control::withinBudget,
                        target.interfaceIndex(), source, destination, hardware);
                return candidate.map(value -> new Observation(value.interfaceIndex(),
                        value.localAddress().getHostAddress(), value.target().getHostAddress(),
                        value.macAddress(), value.capturedAt()));
            } catch (AdapterSelectionException exception) {
                throw exception.ioException();
            }
        }, reservation);
    }

    private static boolean isCurrent(NetworkInterface current, WindowsScan.LocalNetwork expected,
                                     Inet4Address source) throws SocketException {
        return current != null && current.isUp()
                && current.getInterfaceAddresses().stream().anyMatch(address ->
                source.equals(address.getAddress()) && address.getNetworkPrefixLength() == expected.prefixLength());
    }

    private static Inet4Address ipv4(String address) throws IOException {
        try {
            InetAddress parsed = InetAddress.ofLiteral(address);
            if (parsed instanceof Inet4Address ipv4) {
                return ipv4;
            }
        } catch (IllegalArgumentException exception) {
            throw new IOException("Endereço IPv4 inválido no plano da busca", exception);
        }
        throw new IOException("Endereço IPv4 inválido no plano da busca");
    }

    public record Observation(int interfaceIndex, String localAddress, String address,
                              String macAddress, Instant observedAt) {
        public Observation {
            if (interfaceIndex <= 0 || localAddress == null || address == null || macAddress == null
                    || !macAddress.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}")) {
                throw new IllegalArgumentException("Evidência IPv4 inválida");
            }
            Objects.requireNonNull(observedAt);
        }
    }

    private static final class AdapterSelectionException extends RuntimeException {
        private final IOException ioException;

        private AdapterSelectionException(IOException ioException) {
            super(ioException);
            this.ioException = ioException;
        }

        IOException ioException() {
            return ioException;
        }
    }
}
