package br.com.lumenet.device;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "target_policy_audit")
public class TargetPolicyAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String cidr;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TargetPolicyAuditAction action;

    @Column(nullable = false, length = 100)
    private String actor;

    @Column(name = "changed_at_utc", nullable = false)
    private Instant changedAtUtc;

    protected TargetPolicyAudit() {
    }

    public TargetPolicyAudit(String cidr, TargetPolicyAuditAction action, String actor) {
        this.cidr = cidr;
        this.action = action;
        this.actor = actor;
    }

    @PrePersist
    void initializeChangedAtUtc() {
        if (changedAtUtc == null) {
            changedAtUtc = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public String getCidr() {
        return cidr;
    }

    public TargetPolicyAuditAction getAction() {
        return action;
    }

    public String getActor() {
        return actor;
    }

    public Instant getChangedAtUtc() {
        return changedAtUtc;
    }
}
