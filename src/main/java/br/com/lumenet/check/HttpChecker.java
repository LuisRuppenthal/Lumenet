package br.com.lumenet.check;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

import br.com.lumenet.device.AllowedTargetPolicy;
import br.com.lumenet.device.Device;
import org.springframework.stereotype.Component;

@Component
public class HttpChecker implements Checker {

    private final AllowedTargetPolicy allowedTargetPolicy;
    private final HttpClient httpClient;

    public HttpChecker() {
        this(new AllowedTargetPolicy());
    }

    public HttpChecker(AllowedTargetPolicy allowedTargetPolicy) {
        this.allowedTargetPolicy = allowedTargetPolicy;
        this.httpClient = null;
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

        String rejectionReason = allowedTargetPolicy.rejectionReason(host);
        if (rejectionReason != null) {
            return TcpCheckOutcome.failed(0, rejectionReason);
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
        try {
            HttpClient client = httpClient == null
                    ? HttpClient.newBuilder()
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .connectTimeout(Duration.ofMillis(timeoutMs))
                            .build()
                    : httpClient;

            HttpRequest request = HttpRequest.newBuilder(
                            URI.create("http://" + uriHost(host) + ":" + port + httpPath))
                    .timeout(Duration.ofMillis(timeoutMs))
                    .GET()
                    .build();

            HttpResponse<Void> response = client.send(
                    request,
                    HttpResponse.BodyHandlers.discarding()
            );
            long latencyMs = elapsedMillis(startedAt);
            int receivedStatus = response.statusCode();

            if (receivedStatus == expectedStatus) {
                return TcpCheckOutcome.successful(latencyMs);
            }

            if (receivedStatus >= 300 && receivedStatus <= 399) {
                return TcpCheckOutcome.failed(
                        latencyMs,
                        "Redirecionamento HTTP não é seguido"
                );
            }

            return TcpCheckOutcome.failed(
                    latencyMs,
                    "Status HTTP recebido " + receivedStatus
                            + ", esperado " + expectedStatus
            );
        } catch (HttpTimeoutException exception) {
            return TcpCheckOutcome.failed(elapsedMillis(startedAt), "Tempo limite excedido");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return TcpCheckOutcome.failed(elapsedMillis(startedAt), "Verificação HTTP interrompida");
        } catch (IOException | IllegalArgumentException exception) {
            return TcpCheckOutcome.failed(
                    elapsedMillis(startedAt),
                    "Não foi possível conectar ao endereço"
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
}
