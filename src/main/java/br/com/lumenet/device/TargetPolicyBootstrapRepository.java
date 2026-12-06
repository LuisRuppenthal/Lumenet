package br.com.lumenet.device;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TargetPolicyBootstrapRepository
        extends JpaRepository<TargetPolicyBootstrap, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select bootstrap from TargetPolicyBootstrap bootstrap where bootstrap.id = :id")
    Optional<TargetPolicyBootstrap> findByIdForUpdate(@Param("id") Integer id);
}
