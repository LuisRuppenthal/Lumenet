package br.com.lumenet.incident;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {

    Optional<Incident> findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
            UUID deviceId,
            IncidentStatus status
    );

    Page<Incident> findByStatus(IncidentStatus status, Pageable pageable);
}
