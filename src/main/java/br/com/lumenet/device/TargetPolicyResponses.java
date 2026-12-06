package br.com.lumenet.device;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class TargetPolicyResponses {

    private TargetPolicyResponses() {
    }

    public record CidrResponse(
            UUID id,
            String cidr,
            Instant createdAtUtc,
            String actor
    ) {
    }

    public record AuditResponse(
            UUID id,
            String cidr,
            TargetPolicyAuditAction action,
            String actor,
            Instant changedAtUtc
    ) {
    }

    public record PagedCidrResponse(
            List<CidrResponse> items,
            long total,
            Integer nextPage
    ) {
    }

    public record PagedAuditResponse(
            List<AuditResponse> items,
            long total,
            Integer nextPage
    ) {
    }
}
