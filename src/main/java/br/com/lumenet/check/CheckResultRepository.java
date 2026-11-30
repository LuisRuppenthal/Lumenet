package br.com.lumenet.check;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckResultRepository extends JpaRepository<CheckResult, UUID> {

    Page<CheckResult> findByDevice_IdAndCheckedAtUtcBetween(
            UUID deviceId,
            Instant from,
            Instant to,
            Pageable pageable
    );
}
