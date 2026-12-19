package br.com.lumenet.agent.windows;

import java.net.URI;
import java.time.Clock;

import javax.net.ssl.SSLContext;

public final class AgentChannelTestSupport {
    public static AgentChannelClient client(URI server, AgentChannelClient.Store store, SSLContext ssl) {
        AgentSecureTransport transport = new AgentSecureTransport(server, ssl);
        return new AgentChannelClient(store, (path, body, secret) ->
                transport.postJsonResponse(path, body, secret), Clock.systemUTC());
    }

    private AgentChannelTestSupport() {
    }
}
