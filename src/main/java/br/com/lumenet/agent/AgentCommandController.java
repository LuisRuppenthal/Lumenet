package br.com.lumenet.agent;

import java.time.Instant;
import java.util.UUID;

import jakarta.validation.Valid;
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
@RequestMapping("/agent-channel/commands")
@ConditionalOnProperty(name = {"lumenet.agent.channel.enabled", "lumenet.agent.commands.enabled"}, havingValue = "true")
class AgentCommandController {
    private final AgentCommandService commands;

    AgentCommandController(AgentCommandService commands) {
        this.commands = commands;
    }

    @PostMapping("/next")
    ResponseEntity<AgentCommandService.Command> next(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody IdentityRequest request) {
        var command = commands.claimNext(request.agentId(), request.siteId(),
                AgentChannelController.credential(authorization));
        return command.map(value -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value))
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @PostMapping("/failure")
    ResponseEntity<Void> failure(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody FailureRequest request) {
        commands.acceptFailure(request.agentId(), request.siteId(), AgentChannelController.credential(authorization),
                request.commandId(), request.commandExpiresAt(), request.outcome());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    record IdentityRequest(@NotNull UUID agentId, @NotNull UUID siteId) {
    }

    record FailureRequest(@NotNull UUID agentId, @NotNull UUID siteId, @NotNull UUID commandId,
                          @NotNull Instant commandExpiresAt, @NotNull AgentCommandService.FailureOutcome outcome) {
    }
}
