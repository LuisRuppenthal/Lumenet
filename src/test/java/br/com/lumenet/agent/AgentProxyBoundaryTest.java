package br.com.lumenet.agent;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentProxyBoundaryTest {

    @Test
    void disabledBoundaryDeniesAgentEvenWithForgedProxyHeaders() throws Exception {
        var filter = new AgentProxyBoundary(0, null);
        var request = new MockHttpServletRequest("GET", "/agent-channel/probe");
        request.setServletPath("/agent-channel/probe");
        request.addHeader("Forwarded", "proto=https");
        request.addHeader("X-Forwarded-Proto", "https");
        request.addHeader("X-Forwarded-Client-Cert", "forjado");
        request.setRemoteAddr("127.0.0.1");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(404, response.getStatus());
    }

    @Test
    void ordinaryApiStillWorksAndInvalidPinCannotEnableBoundary() throws Exception {
        var filter = new AgentProxyBoundary(0, null);
        var request = new MockHttpServletRequest("GET", "/api/devices");
        request.setServletPath("/api/devices");
        var chain = new MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        assertThrows(IllegalArgumentException.class, () -> new AgentProxyBoundary(9000, "forjado"));
    }

    @Test
    void blocksIncludedAgentDispatchAndMissingTlsConfiguration() throws Exception {
        var filter = new AgentProxyBoundary(0, null);
        var request = new MockHttpServletRequest("GET", "/api/devices");
        request.setServletPath("/api/devices");
        request.setAttribute("jakarta.servlet.include.servlet_path", "/agent-channel/probe");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        assertEquals(404, response.getStatus());
        var env = new MockEnvironment().withProperty("lumenet.agent.proxy.enabled", "true");
        assertThrows(IllegalStateException.class,
                () -> new AgentProxyBoundaryConfiguration().agentProxySettings(env));
    }
}
