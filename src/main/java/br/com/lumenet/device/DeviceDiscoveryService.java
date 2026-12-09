package br.com.lumenet.device;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
    private final Duration maxDuration;
    private final AtomicBoolean discoveryInProgress = new AtomicBoolean();

    @Autowired
    public DeviceDiscoveryService(AllowedTargetPolicy allowedTargetPolicy) {
        this(
                allowedTargetPolicy,
                InetAddress::isReachable,
                new SystemMacAddressResolver(),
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
        this.allowedTargetPolicy = allowedTargetPolicy;
        this.reachabilityProbe = reachabilityProbe;
        this.macAddressResolver = macAddressResolver;
        this.maxDuration = maxDuration;
    }

    public DeviceDiscoveryStatusResponse status() {
        return new DeviceDiscoveryStatusResponse(allowedTargetPolicy.hasAllowedCidrs());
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
            return scan(network);
        } finally {
            discoveryInProgress.set(false);
        }
    }

    private DeviceDiscoveryResponse scan(CidrRange network) {
        int addressCount = network.addressCount().intValueExact();
        List<InetAddress> addresses = new ArrayList<>(addressCount);
        for (int index = 0; index < addressCount; index++) {
            addresses.add(network.addressAt(index));
        }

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
