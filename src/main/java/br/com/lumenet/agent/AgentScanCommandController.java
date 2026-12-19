package br.com.lumenet.agent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/agent-channel/scans")
@ConditionalOnProperty(name = {"lumenet.agent.channel.enabled", "lumenet.agent.commands.enabled",
        "lumenet.agent.scans.enabled"},
        havingValue = "true")
class AgentScanCommandController {
    private final AgentScanCommandService scans;

    AgentScanCommandController(AgentScanCommandService scans) {
        this.scans = scans;
    }

    @PostMapping("/next")
    ResponseEntity<AgentScanCommandService.Command> next(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody IdentityRequest request) {
        Optional<AgentScanCommandService.Command> command = scans.claimNext(request.agentId(), request.siteId(),
                AgentChannelController.credential(authorization));
        return command.map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PostMapping("/{commandId}/result")
    ResponseEntity<Void> result(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID commandId,
            @Valid @RequestBody ResultRequest request) {
        scans.acceptResult(request.agentId(), request.siteId(), AgentChannelController.credential(authorization),
                commandId, request.commandExpiresAt(), request.complete(), request.candidateCount(), request.reason());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/{commandId}/finish")
    ResponseEntity<Void> finish(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @PathVariable UUID commandId,
            @Valid @RequestBody IdentityRequest request) {
        scans.finish(request.agentId(), request.siteId(), AgentChannelController.credential(authorization),
                commandId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    record IdentityRequest(@NotNull UUID agentId, @NotNull UUID siteId) {
    }

    record ResultRequest(@NotNull UUID agentId, @NotNull UUID siteId, @NotNull Instant commandExpiresAt,
                         boolean complete, @Min(0) @Max(256) int candidateCount,
                         @Size(max = 300) String reason) {
    }
}
