package br.com.lumenet.device;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AllowedTargetCidrRepository extends JpaRepository<AllowedTargetCidr, UUID> {

    boolean existsByCidr(String cidr);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select cidr from AllowedTargetCidr cidr where cidr.id = :id")
    Optional<AllowedTargetCidr> findByIdForUpdate(@Param("id") UUID id);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM agent_scan_coordination WHERE active_command_id IS NOT NULL)",
            nativeQuery = true)
    boolean hasActiveScan();
}
