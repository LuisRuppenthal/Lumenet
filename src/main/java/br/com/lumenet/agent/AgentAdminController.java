package br.com.lumenet.agent;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.com.lumenet.agent.windows.WindowsAgentStatus;
import br.com.lumenet.agent.windows.WindowsNetworkInterfaces;
import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtAuthorizationFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/agents")
@ConditionalOnProperty(name = "lumenet.agent.channel.enabled", havingValue = "true")
class AgentAdminController {
    private final AgentBindingService bindings;
    private final AgentStatusService status;

    AgentAdminController(AgentBindingService bindings, AgentStatusService status) {
        this.bindings = bindings;
        this.status = status;
    }

    @PostMapping("/pairing-codes")
    ResponseEntity<AgentBindingService.PairingCode> pairingCode(
            HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE) String actor) {
        requireAuthorized(request, role);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.createPairingCode(role, actor));
    }

    @PostMapping("/{agentId}/renewal-codes")
    ResponseEntity<AgentBindingService.PairingCode> renewalCode(
            @PathVariable UUID agentId, HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE) String actor) {
        requireAuthorized(request, role);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.createRenewalCode(agentId, role, actor));
    }

    @DeleteMapping("/{agentId}")
    ResponseEntity<Void> revoke(@PathVariable UUID agentId, HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE) String actor) {
        requireAuthorized(request, role);
        bindings.revoke(agentId, role, actor);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/{agentId}/status")
    ResponseEntity<StatusResponse> status(@PathVariable UUID agentId, HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role) {
        requireAuthorized(request, role);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(StatusResponse.from(status.status(agentId, AgentBindingService.DEFAULT_SITE)));
    }

    private static void requireAuthorized(HttpServletRequest request, AppUserRole role) {
        if (role != AppUserRole.ADMIN) {
            throw new AgentAccessDeniedException("Perfil insuficiente para esta operação");
        }
        if (!request.isSecure()
                || !(request.getAttribute("jakarta.servlet.request.cipher_suite") instanceof String)) {
            throw new AgentAccessDeniedException("A operação exige HTTPS direto até o servidor");
        }
    }

    record StatusResponse(UUID agentId, UUID siteId, Instant lastCommunication, boolean available,
                          AgentStatusService.Availability reason, InventoryResponse currentInventory) {
        static StatusResponse from(AgentStatusService.Status status) {
            var report = status.currentInventory();
            return new StatusResponse(status.agentId(), status.siteId(), status.lastCommunication(), status.available(),
                    status.reason(), report == null ? null : new InventoryResponse(report.capturedAt(),
                    report.networkState(), report.interfaces().stream().map(InterfaceResponse::from).toList(),
                    report.limitations()));
        }
    }

    record InventoryResponse(Instant capturedAt, WindowsAgentStatus.NetworkState networkState,
                             List<InterfaceResponse> interfaces, List<WindowsAgentStatus.InventoryLimitation> limitations) {
    }

    record InterfaceResponse(String name, String displayName, int index, boolean up, boolean virtual,
                             List<WindowsNetworkInterfaces.Ipv4Address> ipv4Addresses, boolean ipv4Candidate,
                             List<WindowsNetworkInterfaces.InterfaceLimitation> limitations) {
        static InterfaceResponse from(WindowsNetworkInterfaces.LocalInterface network) {
            return new InterfaceResponse(network.name(), network.displayName(), network.index(), network.up(),
                    network.virtual(), network.ipv4Addresses(), network.ipv4Candidate(), network.limitations());
        }
    }
}
