package br.com.lumenet.check;

import java.io.IOException;
import java.net.InetAddress;

import br.com.lumenet.device.AllowedTargetPolicy;
import br.com.lumenet.device.Device;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class IcmpChecker implements Checker {

    @FunctionalInterface
    interface ReachabilityProbe {
        boolean isReachable(InetAddress address, int timeoutMs) throws IOException;
    }

    private final AllowedTargetPolicy allowedTargetPolicy;
    private final ReachabilityProbe reachabilityProbe;

    @Autowired
    public IcmpChecker(AllowedTargetPolicy allowedTargetPolicy) {
        this(
                allowedTargetPolicy,
                (address, timeoutMs) -> address.isReachable(timeoutMs)
        );
    }

    IcmpChecker(
            AllowedTargetPolicy allowedTargetPolicy,
            ReachabilityProbe reachabilityProbe
    ) {
        this.allowedTargetPolicy = allowedTargetPolicy;
        this.reachabilityProbe = reachabilityProbe;
    }

    @Override
    public TcpCheckOutcome check(Device device) {
        if (device == null) {
            return TcpCheckOutcome.failed(0, "O dispositivo não pode ser nulo");
        }
        return check(device.getHost(), device.getTimeoutMs());
    }

    public TcpCheckOutcome check(String host, int timeoutMs) {
        if (host == null || host.isBlank()) {
            return TcpCheckOutcome.failed(0, "O endereço não pode estar vazio");
        }
        if (timeoutMs < 100 || timeoutMs > 10000) {
            return TcpCheckOutcome.failed(
                    0,
                    "O tempo limite deve estar entre 100 ms e 10000 ms"
            );
        }

        AllowedTargetPolicy.TargetResolution target = allowedTargetPolicy.resolveTarget(host);
        if (!target.isAllowed()) {
            return TcpCheckOutcome.targetRejected(target.rejectionReason());
        }

        long startedAt = System.nanoTime();
        InetAddress address = target.addresses().get(0);
        AllowedTargetPolicy.TargetResolution currentTarget =
                allowedTargetPolicy.resolveTarget(address.getHostAddress());
        if (!currentTarget.isAllowed()) {
            return TcpCheckOutcome.targetRejected(currentTarget.rejectionReason());
        }

        try {
            if (reachabilityProbe.isReachable(address, timeoutMs)) {
                return TcpCheckOutcome.successful(elapsedMillis(startedAt), address.getHostAddress());
            }
            return TcpCheckOutcome.failed(
                    elapsedMillis(startedAt),
                    "O dispositivo não respondeu à verificação ICMP",
                    address.getHostAddress()
            );
        } catch (IOException exception) {
            return TcpCheckOutcome.failed(
                    elapsedMillis(startedAt),
                    "Não foi possível verificar o endereço por ICMP",
                    address.getHostAddress()
            );
        }
    }

    private long elapsedMillis(long startedAt) {
        return Math.max(0, (System.nanoTime() - startedAt) / 1_000_000);
    }
}
