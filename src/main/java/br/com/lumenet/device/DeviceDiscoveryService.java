package br.com.lumenet.device;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class DeviceDiscoveryService {

    static final int MAX_ADDRESSES = 256;
    static final int MAX_CONCURRENT_PROBES = 32;
    static final int PROBE_TIMEOUT_MILLISECONDS = 250;
    static final Duration MAX_DURATION = Duration.ofSeconds(5);

    private final AllowedTargetPolicy allowedTargetPolicy;
    private final ReachabilityProbe reachabilityProbe;
    private final MacAddressResolver macAddressResolver;
    private final LocalNetworkResolver localNetworkResolver;
    private final Duration maxDuration;
    private final AtomicBoolean discoveryInProgress = new AtomicBoolean();

    @Autowired
    public DeviceDiscoveryService(AllowedTargetPolicy allowedTargetPolicy) {
        this(
                allowedTargetPolicy,
                InetAddress::isReachable,
                new SystemMacAddressResolver(),
                new SystemLocalNetworkResolver(),
                MAX_DURATION
        );
    }

    DeviceDiscoveryService(
            AllowedTargetPolicy allowedTargetPolicy,
            ReachabilityProbe reachabilityProbe
    ) {
        this(allowedTargetPolicy, reachabilityProbe, host -> null, MAX_DURATION);
    }

    DeviceDiscoveryService(
            AllowedTargetPolicy allowedTargetPolicy,
            ReachabilityProbe reachabilityProbe,
            Duration maxDuration
    ) {
        this(allowedTargetPolicy, reachabilityProbe, host -> null, maxDuration);
    }

    DeviceDiscoveryService(
            AllowedTargetPolicy allowedTargetPolicy,
            ReachabilityProbe reachabilityProbe,
            MacAddressResolver macAddressResolver,
            Duration maxDuration
    ) {
        this(
                allowedTargetPolicy,
                reachabilityProbe,
                macAddressResolver,
                new SystemLocalNetworkResolver(),
                maxDuration
        );
    }

    DeviceDiscoveryService(
            AllowedTargetPolicy allowedTargetPolicy,
            ReachabilityProbe reachabilityProbe,
            MacAddressResolver macAddressResolver,
            LocalNetworkResolver localNetworkResolver,
            Duration maxDuration
    ) {
        this.allowedTargetPolicy = allowedTargetPolicy;
        this.reachabilityProbe = reachabilityProbe;
        this.macAddressResolver = macAddressResolver;
        this.localNetworkResolver = localNetworkResolver;
        this.maxDuration = maxDuration;
    }

    public DeviceDiscoveryStatusResponse status() {
        return new DeviceDiscoveryStatusResponse(allowedTargetPolicy.hasAllowedCidrs());
    }

    public boolean isHostMacMismatch(String host, Collection<String> macAddresses) {
        if (host == null || host.isBlank() || macAddresses == null
                || !allowedTargetPolicy.isAllowed(host)) {
            return false;
        }

        Set<String> normalizedMacAddresses = new LinkedHashSet<>();
        for (String macAddress : macAddresses) {
            if (macAddress != null && !macAddress.isBlank()) {
                normalizedMacAddresses.add(Device.normalizeMacAddress(macAddress));
            }
        }
        if (normalizedMacAddresses.isEmpty()) {
            return false;
        }

        String observedMacAddress = macAddressResolver.resolve(host);
        return observedMacAddress != null
                && !normalizedMacAddresses.contains(
                        Device.normalizeMacAddress(observedMacAddress)
                );
    }

    public DeviceDiscoveryResponse discover(String cidr) {
        if (!allowedTargetPolicy.hasAllowedCidrs()) {
            throw new DeviceDiscoveryException(
                    "Nenhum CIDR autorizado está configurado para a descoberta"
            );
        }

        CidrRange network = CidrRange.parseLiteral(cidr);
        if (network == null) {
            throw new DeviceDiscoveryException("Informe um CIDR IPv4 ou IPv6 válido");
        }
        if (!allowedTargetPolicy.isCidrContainedInAllowedNetwork(cidr)) {
            throw new DeviceDiscoveryException(
                    "A rede informada não está integralmente contida em um CIDR autorizado"
            );
        }
        if (network.addressCount().compareTo(BigInteger.valueOf(MAX_ADDRESSES)) > 0) {
            throw new DeviceDiscoveryException(
                    "A rede excede o limite de " + MAX_ADDRESSES + " endereços por descoberta"
            );
        }
        if (!discoveryInProgress.compareAndSet(false, true)) {
            throw new DeviceDiscoveryInProgressException();
        }

        try {
            int addressCount = network.addressCount().intValueExact();
            List<InetAddress> addresses = new ArrayList<>(addressCount);
            for (int index = 0; index < addressCount; index++) {
                addresses.add(network.addressAt(index));
            }
            return scan(addresses);
        } finally {
            discoveryInProgress.set(false);
        }
    }

    public DeviceMacRecoveryResult recoverHost(Collection<String> macAddresses) {
        Set<String> normalizedMacAddresses = new LinkedHashSet<>();
        if (macAddresses != null) {
            for (String macAddress : macAddresses) {
                if (macAddress != null && !macAddress.isBlank()) {
                    normalizedMacAddresses.add(
                            Device.normalizeMacAddress(macAddress)
                    );
                }
            }
        }
        if (normalizedMacAddresses.isEmpty()) {
            return new DeviceMacRecoveryResult(
                    null,
                    "Nenhum MAC foi cadastrado para o dispositivo"
            );
        }

        List<CidrRange> authorizedNetworks = allowedTargetPolicy.allowedRanges();
        if (authorizedNetworks.isEmpty()) {
            return new DeviceMacRecoveryResult(null, "Nenhum CIDR autorizado está configurado");
        }
        List<CidrRange> localNetworks;
        try {
            localNetworks = localNetworkResolver.resolve();
        } catch (DeviceDiscoveryException exception) {
            return new DeviceMacRecoveryResult(null, exception.getMessage());
        }
        List<CidrRange> networks = intersectNetworks(authorizedNetworks, localNetworks);
        if (networks.isEmpty()) {
            return new DeviceMacRecoveryResult(
                    null,
                    "Nenhum CIDR autorizado está diretamente conectado ao Lumenet"
            );
        }
        BigInteger totalAddresses = networks.stream()
                .map(CidrRange::addressCount)
                .reduce(BigInteger.ZERO, BigInteger::add);
        if (totalAddresses.compareTo(BigInteger.valueOf(MAX_ADDRESSES)) > 0) {
            return new DeviceMacRecoveryResult(
                    null,
                    "A recuperação automática excede o limite de "
                            + MAX_ADDRESSES + " endereços locais autorizados"
            );
        }
        if (!discoveryInProgress.compareAndSet(false, true)) {
            return new DeviceMacRecoveryResult(null, "Outra descoberta está em andamento");
        }

        try {
            Map<String, InetAddress> addressesByHost = new LinkedHashMap<>();
            for (CidrRange network : networks) {
                int addressCount = network.addressCount().intValueExact();
                for (int index = 0; index < addressCount; index++) {
                    InetAddress address = network.addressAt(index);
                    addressesByHost.putIfAbsent(address.getHostAddress(), address);
                }
            }
            List<DeviceDiscoveryCandidate> candidates =
                    scan(new ArrayList<>(addressesByHost.values())).candidates();
            List<String> matchingHosts = candidates.stream()
                    .filter(candidate -> candidate.macAddress() != null)
                    .filter(candidate -> normalizedMacAddresses.contains(
                            Device.normalizeMacAddress(candidate.macAddress())
                    ))
                    .map(DeviceDiscoveryCandidate::host)
                    .distinct()
                    .toList();
            if (matchingHosts.size() == 1
                    && allowedTargetPolicy.isAllowed(matchingHosts.get(0))) {
                return new DeviceMacRecoveryResult(matchingHosts.get(0), null);
            }
            if (matchingHosts.size() > 1) {
                return new DeviceMacRecoveryResult(
                        null,
                        "Mais de um endereço corresponde aos MACs cadastrados"
                );
            }
            return new DeviceMacRecoveryResult(
                    null,
                    "Nenhum dispositivo com os MACs cadastrados foi encontrado"
            );
        } finally {
            discoveryInProgress.set(false);
        }
    }

    private List<CidrRange> intersectNetworks(
            List<CidrRange> authorizedNetworks,
            List<CidrRange> localNetworks
    ) {
        Map<String, CidrRange> intersections = new LinkedHashMap<>();
        for (CidrRange authorized : authorizedNetworks) {
            for (CidrRange local : localNetworks) {
                CidrRange intersection = authorized.intersection(local);
                if (intersection != null) {
                    intersections.putIfAbsent(intersection.normalizedCidr(), intersection);
                }
            }
        }
        List<CidrRange> distinct = new ArrayList<>(intersections.values());
        return distinct.stream()
                .filter(candidate -> distinct.stream().noneMatch(other ->
                        !other.normalizedCidr().equals(candidate.normalizedCidr())
                                && other.contains(candidate)))
                .toList();
    }

    private DeviceDiscoveryResponse scan(List<InetAddress> addresses) {
        ExecutorService executor = Executors.newFixedThreadPool(
                MAX_CONCURRENT_PROBES,
                Thread.ofVirtual().factory()
        );
        CompletionService<DeviceDiscoveryCandidate> completionService =
                new ExecutorCompletionService<>(executor);
        List<Future<DeviceDiscoveryCandidate>> tasks =
                new ArrayList<>(addresses.size());
        List<DeviceDiscoveryCandidate> candidates = new ArrayList<>();
        long deadline = System.nanoTime() + maxDuration.toNanos();

        try {
            for (InetAddress address : addresses) {
                tasks.add(completionService.submit(() -> probeCandidate(address)));
            }

            for (int completed = 0; completed < tasks.size(); completed++) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                Future<DeviceDiscoveryCandidate> finished = completionService.poll(
                        remaining,
                        TimeUnit.NANOSECONDS
                );
                if (finished == null) {
                    break;
                }
                DeviceDiscoveryCandidate candidate = finished.get();
                if (candidate != null) {
                    candidates.add(candidate);
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new DeviceDiscoveryException("A descoberta foi interrompida");
        } catch (ExecutionException exception) {
            throw new IllegalStateException("Não foi possível concluir a descoberta", exception);
        } finally {
            tasks.forEach(task -> task.cancel(true));
            executor.shutdownNow();
        }

        return new DeviceDiscoveryResponse(candidates);
    }

    private DeviceDiscoveryCandidate probeCandidate(InetAddress address) {
        String host = address.getHostAddress();
        if (!allowedTargetPolicy.isAllowed(host)) {
            return null;
        }
        try {
            if (!reachabilityProbe.isReachable(address, PROBE_TIMEOUT_MILLISECONDS)
                    || !allowedTargetPolicy.isAllowed(host)) {
                return null;
            }
        } catch (IOException | RuntimeException exception) {
            return null;
        }

        String macAddress;
        try {
            macAddress = macAddressResolver.resolve(host);
        } catch (RuntimeException exception) {
            macAddress = null;
        }
        return new DeviceDiscoveryCandidate(host, macAddress);
    }
}

@FunctionalInterface
interface ReachabilityProbe {

    boolean isReachable(InetAddress address, int timeoutMilliseconds) throws IOException;
}
