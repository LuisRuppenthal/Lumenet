package br.com.lumenet.agent;

import java.time.Instant;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtAuthorizationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/agents")
@ConditionalOnProperty(name = {"lumenet.agent.channel.enabled", "lumenet.agent.commands.enabled",
        "lumenet.agent.scans.enabled"},
        havingValue = "true")
class AgentAdminScanController {
    private final AgentScanCommandService scans;

    AgentAdminScanController(AgentScanCommandService scans) {
        this.scans = scans;
    }

    @PostMapping("/{agentId}/scans")
    ResponseEntity<IssuedScan> requestScan(
            @PathVariable UUID agentId,
            HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE) String actor,
            @Valid @RequestBody ScanRequest body) {
        AgentAdminController.requireAuthorized(request, role);
        AgentScanCommandService.Issued issued = scans.issue(agentId, body.targetCidr(), role, actor);
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
                .body(new IssuedScan(issued.commandId(), issued.siteId(), issued.targetCidr(),
                        issued.issuedAt(), issued.expiresAt()));
    }

    @GetMapping("/{agentId}/scans/{commandId}")
    ResponseEntity<AgentScanCommandService.ScanStatus> scanStatus(
            @PathVariable UUID agentId, @PathVariable UUID commandId, HttpServletRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_ROLE_ATTRIBUTE) AppUserRole role) {
        AgentAdminController.requireAuthorized(request, role);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(scans.status(agentId, commandId));
    }

    record ScanRequest(@NotBlank @Size(max = 100) String targetCidr) {
    }

    record IssuedScan(UUID commandId, UUID siteId, String targetCidr, Instant issuedAt, Instant expiresAt) {
    }
}
