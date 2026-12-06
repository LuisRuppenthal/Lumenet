package br.com.lumenet.device;

import java.net.URI;
import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.auth.JwtAuthorizationFilter;
import br.com.lumenet.device.TargetPolicyResponses.AuditResponse;
import br.com.lumenet.device.TargetPolicyResponses.CidrResponse;
import br.com.lumenet.device.TargetPolicyResponses.PagedAuditResponse;
import br.com.lumenet.device.TargetPolicyResponses.PagedCidrResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/target-cidrs")
public class TargetPolicyController {

    private final TargetPolicyService targetPolicyService;

    public TargetPolicyController(TargetPolicyService targetPolicyService) {
        this.targetPolicyService = targetPolicyService;
    }

    @GetMapping
    public PagedCidrResponse listCidrs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return targetPolicyService.listCidrs(page, size);
    }

    @GetMapping("/audit")
    public PagedAuditResponse listAudit(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size
    ) {
        return targetPolicyService.listAudit(page, size);
    }

    @PostMapping
    public ResponseEntity<CidrResponse> addCidr(
            @RequestBody AddCidrRequest request,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE)
            String actor
    ) {
        CidrResponse response = targetPolicyService.addCidr(
                request == null ? null : request.cidr(),
                actor
        );
        URI location = Objects.requireNonNull(
                URI.create("/api/admin/target-cidrs/" + response.id())
        );
        return ResponseEntity.created(location).body(response);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> removeCidr(
            @PathVariable UUID id,
            @RequestAttribute(JwtAuthorizationFilter.AUTHENTICATED_USERNAME_ATTRIBUTE)
            String actor
    ) {
        targetPolicyService.removeCidr(id, actor);
        return ResponseEntity.noContent().build();
    }

    public record AddCidrRequest(String cidr) {
    }
}
