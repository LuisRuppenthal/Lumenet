package br.com.lumenet.incident;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IncidentRepository extends JpaRepository<Incident, UUID> {

    Optional<Incident> findFirstByDevice_IdAndStatusOrderByOpenedAtUtcDesc(
            UUID deviceId,
            IncidentStatus status
    );

    Page<Incident> findByStatus(IncidentStatus status, Pageable pageable);

    @Query(value = """
            SELECT d.id AS "deviceId",
                   d.name AS "deviceName",
                   COUNT(i.id) AS "incidentCount"
            FROM incident i
            JOIN device d ON d.id = i.device_id
            WHERE i.opened_at_utc >= :from
                AND i.opened_at_utc <= :to
            GROUP BY d.id, d.name
            ORDER BY COUNT(i.id) DESC, d.name ASC
            """, nativeQuery = true)
    List<DeviceIncidentStatistics> findMostUnstableBetween(
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );
}
