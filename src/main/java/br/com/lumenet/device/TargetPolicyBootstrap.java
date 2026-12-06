package br.com.lumenet.device;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "target_policy_bootstrap")
public class TargetPolicyBootstrap {

    @Id
    private Integer id;

    @Column(name = "completed_at_utc")
    private Instant completedAtUtc;

    protected TargetPolicyBootstrap() {
    }

    public TargetPolicyBootstrap(Integer id) {
        this.id = id;
    }

    public boolean isComplete() {
        return completedAtUtc != null;
    }

    public Instant getCompletedAtUtc() {
        return completedAtUtc;
    }

    void complete(Instant completedAtUtc) {
        this.completedAtUtc = completedAtUtc;
    }
}
