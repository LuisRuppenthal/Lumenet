package br.com.lumenet.device;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

@Entity
@Table(name = "allowed_target_cidr")
public class AllowedTargetCidr {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 100)
    private String cidr;

    @Column(name = "created_at_utc", nullable = false)
    private Instant createdAtUtc;

    @Column(name = "created_by", nullable = false, length = 100)
    private String createdBy;

    protected AllowedTargetCidr() {
    }

    public AllowedTargetCidr(String cidr, String createdBy) {
        this.cidr = cidr;
        this.createdBy = createdBy;
    }

    @PrePersist
    void initializeCreatedAtUtc() {
        if (createdAtUtc == null) {
            createdAtUtc = Instant.now();
        }
    }

    public UUID getId() {
        return id;
    }

    public String getCidr() {
        return cidr;
    }

    public Instant getCreatedAtUtc() {
        return createdAtUtc;
    }

    public String getCreatedBy() {
        return createdBy;
    }
}
