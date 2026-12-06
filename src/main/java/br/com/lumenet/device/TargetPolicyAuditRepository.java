package br.com.lumenet.device;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TargetPolicyAuditRepository extends JpaRepository<TargetPolicyAudit, UUID> {
}
