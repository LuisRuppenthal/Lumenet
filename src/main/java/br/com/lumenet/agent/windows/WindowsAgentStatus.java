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
        boolean hasCandidate = interfaces.stream().anyMatch(WindowsNetworkInterfaces.LocalInterface::ipv4Candidate);
        return new Report(clock.instant(), hasCandidate ? NetworkState.IPV4_CANDIDATE_PRESENT
                : NetworkState.NO_IPV4_CANDIDATE, interfaces);
    }

    public enum NetworkState {
        IPV4_CANDIDATE_PRESENT,
        NO_IPV4_CANDIDATE
    }

    public enum InventoryLimitation {
        IPV4_ONLY,
        UNUSABLE_IPV4_ADDRESSES_OMITTED,
        ADDRESSES_MAY_BE_FILTERED_BY_PERMISSIONS,
        VIRTUAL_FLAG_DOES_NOT_IDENTIFY_ALL_VIRTUAL_ADAPTERS,
        SNAPSHOT_NOT_ATOMIC,
        CONNECTIVITY_AUTHORIZATION_AND_IDENTITY_NOT_VERIFIED
    }

    public record Report(Instant capturedAt, NetworkState networkState,
                         List<WindowsNetworkInterfaces.LocalInterface> interfaces) {
        public Report {
            Objects.requireNonNull(capturedAt);
            Objects.requireNonNull(networkState);
            interfaces = List.copyOf(interfaces);
        }

        public List<InventoryLimitation> limitations() {
            return List.of(InventoryLimitation.IPV4_ONLY,
                    InventoryLimitation.UNUSABLE_IPV4_ADDRESSES_OMITTED,
                    InventoryLimitation.ADDRESSES_MAY_BE_FILTERED_BY_PERMISSIONS,
                    InventoryLimitation.VIRTUAL_FLAG_DOES_NOT_IDENTIFY_ALL_VIRTUAL_ADAPTERS,
                    InventoryLimitation.SNAPSHOT_NOT_ATOMIC,
                    InventoryLimitation.CONNECTIVITY_AUTHORIZATION_AND_IDENTITY_NOT_VERIFIED);
        }
    }
}
