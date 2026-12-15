package br.com.lumenet.check;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;

import br.com.lumenet.device.AllowedTargetPolicy;
import br.com.lumenet.device.Device;
import org.springframework.stereotype.Component;

@Component
public class HttpChecker implements Checker {

    private final AllowedTargetPolicy allowedTargetPolicy;

    public HttpChecker(AllowedTargetPolicy allowedTargetPolicy) {
        this.allowedTargetPolicy = allowedTargetPolicy;
    }

    @Override
    public TcpCheckOutcome check(Device device) {
        if (device == null) {
            return TcpCheckOutcome.failed(0, "O dispositivo não pode ser nulo");
        }
        return check(
                device.getHost(),
                device.getPort(),
                device.getHttpPath(),
                device.getExpectedStatus(),
                device.getTimeoutMs()
        );
    }

    public TcpCheckOutcome check(
            String host,
            int port,
            String httpPath,
            int expectedStatus,
            int timeoutMs
    ) {
        if (host == null || host.isBlank()) {
            return TcpCheckOutcome.failed(0, "O endereço não pode estar vazio");
        }

        AllowedTargetPolicy.TargetResolution target = allowedTargetPolicy.resolveTarget(host);
        if (!target.isAllowed()) {
            return TcpCheckOutcome.targetRejected(target.rejectionReason());
        }

        if (httpPath == null || httpPath.isBlank() || !httpPath.startsWith("/")) {
            return TcpCheckOutcome.failed(0, "O caminho HTTP deve começar com /");
        }

        if (port < 1 || port > 65535) {
            return TcpCheckOutcome.failed(0, "A porta deve estar entre 1 e 65535");
        }

        if (expectedStatus < 100 || expectedStatus > 599) {
            return TcpCheckOutcome.failed(0, "O status esperado deve estar entre 100 e 599");
        }

        if (timeoutMs < 100 || timeoutMs > 10000) {
            return TcpCheckOutcome.failed(0, "O tempo limite deve estar entre 100 ms e 10000 ms");
        }

        long startedAt = System.nanoTime();
        String checkedAddress = null;
        try {
            URI requestUri = URI.create("http://" + uriHost(host) + ":" + port + httpPath);
            String requestTarget = requestTarget(requestUri);
            InetAddress address = target.addresses().get(0);
            AllowedTargetPolicy.TargetResolution currentTarget =
                    allowedTargetPolicy.resolveTarget(address.getHostAddress());
            if (!currentTarget.isAllowed()) {
                return TcpCheckOutcome.targetRejected(currentTarget.rejectionReason());
            }
            checkedAddress = address.getHostAddress();
            int receivedStatus = requestStatus(address, host, port, requestTarget, timeoutMs);
            long latencyMs = elapsedMillis(startedAt);

            if (receivedStatus == expectedStatus) {
                return TcpCheckOutcome.successful(latencyMs, checkedAddress);
            }

            if (receivedStatus >= 300 && receivedStatus <= 399) {
                return TcpCheckOutcome.failed(
                        latencyMs,
                        "Redirecionamento HTTP não é seguido",
                        checkedAddress
                );
            }

            return TcpCheckOutcome.failed(
                    latencyMs,
                    "Status HTTP recebido " + receivedStatus
                            + ", esperado " + expectedStatus,
                    checkedAddress
            );
        } catch (SocketTimeoutException exception) {
            return TcpCheckOutcome.failed(elapsedMillis(startedAt), "Tempo limite excedido", checkedAddress);
        } catch (IOException | IllegalArgumentException exception) {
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

    private String uriHost(String host) {
        if (host.contains(":") && !host.startsWith("[") && !host.endsWith("]")) {
            return "[" + host + "]";
        }
        return host;
    }

    private String requestTarget(URI requestUri) {
        String path = requestUri.getRawPath();
        if (path == null || path.isEmpty()) {
            path = "/";
        }
        return requestUri.getRawQuery() == null
                ? path
                : path + "?" + requestUri.getRawQuery();
    }

    private int requestStatus(
            InetAddress address,
            String host,
            int port,
            String requestTarget,
            int timeoutMs
    ) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(address, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);

            OutputStream output = socket.getOutputStream();
            String hostHeader = uriHost(host) + ":" + port;
            String request = "GET " + requestTarget + " HTTP/1.1\r\n"
                    + "Host: " + hostHeader + "\r\n"
                    + "Connection: close\r\n\r\n";
            output.write(request.getBytes(StandardCharsets.US_ASCII));
            output.flush();
            return readStatusCode(socket.getInputStream());
        }
    }

    private int readStatusCode(InputStream input) throws IOException {
        String statusLine = readLine(input);
        if (statusLine == null) {
            throw new IOException("Resposta HTTP vazia");
        }
        String[] parts = statusLine.split(" ", 3);
        if (parts.length < 2
                || !(parts[0].equals("HTTP/1.0") || parts[0].equals("HTTP/1.1"))) {
            throw new IOException("Resposta HTTP inválida");
        }
        try {
            int status = Integer.parseInt(parts[1]);
            if (status < 100 || status > 599) {
                throw new IOException("Resposta HTTP inválida");
            }
            return status;
        } catch (NumberFormatException exception) {
            throw new IOException("Resposta HTTP inválida", exception);
        }
    }

    private String readLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') {
                return line.toString();
            }
            if (value != '\r') {
                if (line.length() >= 1024) {
                    throw new IOException("Linha de status HTTP muito longa");
                }
                line.append((char) value);
            }
        }
        return line.length() == 0 ? null : line.toString();
    }
}
