package br.com.lumenet.agent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentCommandControllerTest {
    private final AgentCommandService service = mock(AgentCommandService.class);
    private final AgentCommandController controller = new AgentCommandController(service);

    @Test
    void forwardsAuthenticatedRequestsAndDisablesCaching() {
        UUID agent = UUID.randomUUID();
        UUID site = UUID.randomUUID();
        UUID command = UUID.randomUUID();
        Instant expires = Instant.parse("2030-01-01T00:00:30Z");
        String secret = "A".repeat(43);
        var payload = new AgentCommandService.Command("IDENTITY_EVIDENCE", command, UUID.randomUUID(),
                agent, site, "192.0.2.0/24", "192.0.2.1", expires.minusSeconds(30), expires);
        when(service.claimNext(agent, site, secret)).thenReturn(Optional.of(payload), Optional.empty());

        var response = controller.next("Bearer " + secret, new AgentCommandController.IdentityRequest(agent, site));
        assertEquals(payload, response.getBody());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(204, controller.next("Bearer " + secret,
                new AgentCommandController.IdentityRequest(agent, site)).getStatusCode().value());
        var failure = new AgentCommandController.FailureRequest(agent, site, command, expires,
                AgentCommandService.FailureOutcome.UNAVAILABLE);
        assertEquals("no-store", controller.failure("Bearer " + secret, failure).getHeaders().getCacheControl());
        verify(service).acceptFailure(agent, site, secret, command, expires, failure.outcome());
    }
}
