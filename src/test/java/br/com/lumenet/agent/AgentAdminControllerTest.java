package br.com.lumenet.agent;

import br.com.lumenet.auth.AppUserRole;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class AgentAdminControllerTest {
    @Test
    void refusesReaderEvenIfRoutingBypassesTheAdminPathCheck() {
        var bindings = mock(AgentBindingService.class);
        var status = mock(AgentStatusService.class);
        var controller = new AgentAdminController(bindings, status);
        var request = new MockHttpServletRequest();
        request.setSecure(true);
        request.setAttribute("jakarta.servlet.request.cipher_suite", "TLS_TEST");

        assertThrows(AgentAccessDeniedException.class,
                () -> controller.pairingCode(request, AppUserRole.READER, "reader"));
        verifyNoInteractions(bindings, status);
    }
}
