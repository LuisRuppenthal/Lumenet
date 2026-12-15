package br.com.lumenet.agent.windows;

import java.net.SocketException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Local inventory only; it does not establish server connectivity, target
 * authorization, network reachability, or identity.
 */
public final class WindowsAgentStatus {
    private final WindowsNetworkInterfaces networkInterfaces;
    private final Clock clock;

    public WindowsAgentStatus() {
        this(new WindowsNetworkInterfaces(), Clock.systemUTC());
    }

    WindowsAgentStatus(WindowsNetworkInterfaces networkInterfaces, Clock clock) {
        this.networkInterfaces = Objects.requireNonNull(networkInterfaces);
        this.clock = Objects.requireNonNull(clock);
    }

    public Report snapshot() throws SocketException {
        List<WindowsNetworkInterfaces.LocalInterface> interfaces = networkInterfaces.snapshot();
        boolean hasCandidate = interfaces.stream().anyMatch(network -> network.up()
                && network.index() > 0 && !network.ipv4Addresses().isEmpty());
        return new Report(clock.instant(), hasCandidate ? NetworkState.IPV4_CANDIDATE_PRESENT
                : NetworkState.NO_IPV4_CANDIDATE, interfaces);
    }

    public enum NetworkState {
        IPV4_CANDIDATE_PRESENT,
        NO_IPV4_CANDIDATE
    }

    public record Report(Instant capturedAt, NetworkState networkState,
                         List<WindowsNetworkInterfaces.LocalInterface> interfaces) {
        public Report {
            Objects.requireNonNull(capturedAt);
            Objects.requireNonNull(networkState);
            interfaces = List.copyOf(interfaces);
        }
    }
}
