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
                   d.host AS "deviceHost",
                   COUNT(i.id) AS "incidentCount"
            FROM incident i
            JOIN device d ON d.id = i.device_id
            WHERE i.opened_at_utc >= :from
                AND i.opened_at_utc <= :to
            GROUP BY d.id, d.name, d.host
            ORDER BY COUNT(i.id) DESC, d.name ASC
            """, nativeQuery = true)
    List<DeviceIncidentStatistics> findMostUnstableBetween(
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );

    @Query(
            value = """
                    SELECT i.id AS "incidentId",
                           d.id AS "deviceId",
                           d.name AS "deviceName",
                           d.host AS "deviceHost",
                           i.opened_at_utc AS "openedAtUtc",
                           COUNT(l.id) AS "denialCount"
                    FROM incident i
                    JOIN device d ON d.id = i.device_id
                    LEFT JOIN log_event l
                        ON l.event_time_utc >= i.opened_at_utc - INTERVAL '5 minutes'
                        AND l.event_time_utc <= COALESCE(i.closed_at_utc, CURRENT_TIMESTAMP)
                            + INTERVAL '5 minutes'
                        AND l.action IN ('DENY', 'DROP')
                    WHERE i.opened_at_utc >= :from
                        AND i.opened_at_utc <= :to
                    GROUP BY i.id, d.id, d.name, d.host, i.opened_at_utc
                    ORDER BY i.opened_at_utc DESC, i.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(*)
                    FROM incident i
                    WHERE i.opened_at_utc >= :from
                        AND i.opened_at_utc <= :to
                    """,
            nativeQuery = true
    )
    Page<IncidentDenialStatistics> findIncidentDenialsBetween(
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );
}
