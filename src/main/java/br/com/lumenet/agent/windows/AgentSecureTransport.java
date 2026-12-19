package br.com.lumenet.agent.windows;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

public final class AgentSecureTransport {

    private static final int MAX_RESPONSE_BYTES = 256 * 1024;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final Set<String> CHANNEL_PATHS = Set.of(
            "/agent-channel/pair", "/agent-channel/renew", "/agent-channel/status/challenge",
            "/agent-channel/status/inventory", "/agent-channel/commands/next", "/agent-channel/commands/failure",
            "/agent-channel/scans/next");

    private final URI endpoint;
    private final HttpClient client;
    private final Duration timeout;

    public AgentSecureTransport(URI endpoint) {
        this(endpoint, defaultSslContext());
    }

    AgentSecureTransport(URI endpoint, SSLContext sslContext) {
        this(endpoint, sslContext, REQUEST_TIMEOUT);
    }

    AgentSecureTransport(URI endpoint, SSLContext sslContext, Duration timeout) {
        Objects.requireNonNull(endpoint, "O endereço do servidor é obrigatório");
        if (!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getUserInfo() != null || endpoint.getFragment() != null
                || endpoint.getQuery() != null || endpoint.getPort() > 65535) {
            throw new IllegalArgumentException("Informe um endereço HTTPS válido sem credenciais, consulta ou fragmento");
        }
        SSLParameters sslParameters = new SSLParameters();
        sslParameters.setEndpointIdentificationAlgorithm("HTTPS");
        this.endpoint = endpoint;
        this.timeout = Objects.requireNonNull(timeout);
        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("O prazo de comunicação deve ser positivo");
        }
        this.client = HttpClient.newBuilder()
                .sslContext(Objects.requireNonNull(sslContext))
                .sslParameters(sslParameters)
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public byte[] postJson(byte[] body, String credential) throws IOException, InterruptedException {
        return postJsonResponse(body, credential).body();
    }

    public Response postJsonResponse(byte[] body, String credential) throws IOException, InterruptedException {
        return postJsonResponse(endpoint, body, credential);
    }

    Response postJsonResponse(String path, byte[] body, String credential) throws IOException, InterruptedException {
        if (!CHANNEL_PATHS.contains(path) && !isScanResultPath(path)) {
            throw new IllegalArgumentException("Caminho do canal inválido");
        }
        return postJsonResponse(endpoint.resolve(path), body, credential);
    }

    private static boolean isScanResultPath(String path) {
        if (path == null || !path.matches("/agent-channel/scans/[0-9a-f-]{36}/(result|finish)")) {
            return false;
        }
        String[] parts = path.split("/");
        try {
            return UUID.fromString(parts[3]).toString().equals(parts[3]);
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private Response postJsonResponse(URI target, byte[] body, String credential)
            throws IOException, InterruptedException {
        Objects.requireNonNull(body, "O corpo da requisição é obrigatório");
        HttpRequest.Builder request = HttpRequest.newBuilder(target)
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        if (credential != null) {
            if (!credential.matches("[A-Za-z0-9_-]{43}")) {
                throw new IllegalArgumentException("Credencial de agente inválida");
            }
            request.header("Authorization", "Bearer " + credential);
        }
        var pending = client.sendAsync(request.build(), ignored -> new LimitedBodySubscriber());
        HttpResponse<byte[]> response;
        try {
            response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException exception) {
            pending.cancel(true);
            throw new HttpTimeoutException("O prazo de comunicação com o servidor esgotou");
        } catch (InterruptedException exception) {
            pending.cancel(true);
            throw exception;
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof IOException failure) {
                throw failure;
            }
            throw new IOException("Falha na comunicação segura com o servidor", exception.getCause());
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("O servidor recusou a comunicação do agente (HTTP "
                    + response.statusCode() + ")");
        }
        return new Response(response.statusCode(), response.body());
    }

    public record Response(int statusCode, byte[] body) {
    }

    private static SSLContext defaultSslContext() {
        try {
            return SSLContext.getDefault();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("O contexto TLS padrão não está disponível", exception);
        }
    }

    private static final class LimitedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> delegate = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long bytes;

        @Override
        public CompletionStage<byte[]> getBody() {
            return delegate.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            delegate.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                bytes += buffer.remaining();
            }
            if (bytes > MAX_RESPONSE_BYTES) {
                subscription.cancel();
                delegate.onError(new IOException("A resposta do servidor excede o limite permitido"));
                return;
            }
            delegate.onNext(buffers);
        }

        @Override
        public void onError(Throwable error) {
            delegate.onError(error);
        }

        @Override
        public void onComplete() {
            delegate.onComplete();
        }
    }
}
