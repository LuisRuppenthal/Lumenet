package br.com.lumenet.agent;

import java.util.UUID;

import br.com.lumenet.agent.windows.WindowsAgentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/agent-channel")
@ConditionalOnProperty(name = "lumenet.agent.channel.enabled", havingValue = "true")
class AgentChannelController {
    private final AgentBindingService bindings;
    private final AgentStatusService status;

    AgentChannelController(AgentBindingService bindings, AgentStatusService status) {
        this.bindings = bindings;
        this.status = status;
    }

    @PostMapping("/pair")
    ResponseEntity<AgentBindingService.IssuedCredential> pair(@Valid @RequestBody PairRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.redeemPairingCode(request.code()));
    }

    @PostMapping("/renew")
    ResponseEntity<AgentBindingService.IssuedCredential> renew(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody RenewalRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bindings.redeemRenewalCode(request.agentId(), request.siteId(),
                        credential(authorization), request.code()));
    }

    @PostMapping("/status/challenge")
    ResponseEntity<AgentStatusService.Challenge> challenge(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody IdentityRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(status.issueChallenge(request.agentId(), request.siteId(), credential(authorization)));
    }

    @PostMapping("/status/inventory")
    ResponseEntity<Void> inventory(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody InventoryRequest request) {
        status.acceptInventory(request.agentId(), request.siteId(), credential(authorization),
                request.challengeId(), request.report());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    static String credential(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new AgentSecurityException("Credencial de agente inválida ou ausente");
        }
        return authorization.substring("Bearer ".length());
    }

    record PairRequest(@NotBlank String code) {
        @Override
        public String toString() {
            return "PairRequest[code=[PROTEGIDO]]";
        }
    }

    record RenewalRequest(@NotNull UUID agentId, @NotNull UUID siteId, @NotBlank String code) {
        @Override
        public String toString() {
            return "RenewalRequest[agentId=" + agentId + ", siteId=" + siteId + ", code=[PROTEGIDO]]";
        }
    }

    record IdentityRequest(@NotNull UUID agentId, @NotNull UUID siteId) {
    }

    record InventoryRequest(@NotNull UUID agentId, @NotNull UUID siteId, @NotNull UUID challengeId,
                            @NotNull WindowsAgentStatus.Report report) {
    }
}
