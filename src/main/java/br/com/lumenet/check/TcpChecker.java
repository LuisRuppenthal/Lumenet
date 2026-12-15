package br.com.lumenet.check;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

import br.com.lumenet.device.AllowedTargetPolicy;
import br.com.lumenet.device.Device;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class TcpChecker implements Checker {

    @FunctionalInterface
    interface SocketFactory {
        Socket create();
    }

    private final AllowedTargetPolicy allowedTargetPolicy;
    private final SocketFactory socketFactory;

    @Autowired
    public TcpChecker(AllowedTargetPolicy allowedTargetPolicy) {
        this(allowedTargetPolicy, Socket::new);
    }

    TcpChecker(AllowedTargetPolicy allowedTargetPolicy, SocketFactory socketFactory) {
        this.allowedTargetPolicy = allowedTargetPolicy;
        this.socketFactory = socketFactory;
    }

    @Override
    public TcpCheckOutcome check(Device device) {
        if (device == null) {
            return TcpCheckOutcome.failed(0, "O dispositivo não pode ser nulo");
        }
        return check(device.getHost(), device.getPort(), device.getTimeoutMs());
    }

    public TcpCheckOutcome check(String host, int port, int timeoutMs) {
        if (host == null || host.isBlank()) {
            return TcpCheckOutcome.failed(0, "O endereço não pode estar vazio");
        }
        AllowedTargetPolicy.TargetResolution target = allowedTargetPolicy.resolveTarget(host);
        if (!target.isAllowed()) {
            return TcpCheckOutcome.targetRejected(target.rejectionReason());
        }

        long startedAt = System.nanoTime();
        String checkedAddress = null;
        try (Socket socket = socketFactory.create()) {
            InetAddress address = target.addresses().get(0);
            AllowedTargetPolicy.TargetResolution currentTarget =
                    allowedTargetPolicy.resolveTarget(address.getHostAddress());
            if (!currentTarget.isAllowed()) {
                return TcpCheckOutcome.targetRejected(currentTarget.rejectionReason());
            }
            checkedAddress = address.getHostAddress();
            socket.connect(new InetSocketAddress(address, port), timeoutMs);
            long latencyMs = elapsedMillis(startedAt);
            return TcpCheckOutcome.successful(latencyMs, checkedAddress);
        } catch (SocketTimeoutException exception) {
            return TcpCheckOutcome.failed(elapsedMillis(startedAt), "Tempo limite excedido", checkedAddress);
        } catch (IOException exception) {
            return TcpCheckOutcome.failed(
                    elapsedMillis(startedAt),
                    "Não foi possível conectar ao endereço",
                    checkedAddress
            );
        }
    }

    private long elapsedMillis(long startedAt) {
        return Math.max(0, (System.nanoTime() - startedAt) / 1_000_000);
    }
}
