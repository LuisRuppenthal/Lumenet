package br.com.lumenet.check;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CheckResultRepository extends JpaRepository<CheckResult, UUID> {

    @Query(value = """
            SELECT d.id AS "deviceId",
                   d.name AS "deviceName",
                   d.host AS "deviceHost",
                   COUNT(cr.id) AS "totalChecks",
                   COUNT(CASE WHEN cr.success THEN 1 END) AS "successfulChecks"
            FROM device d
            LEFT JOIN check_result cr
                ON cr.device_id = d.id
                AND cr.checked_at_utc >= :from
                AND cr.checked_at_utc <= :to
            GROUP BY d.id, d.name, d.host
            ORDER BY d.name
            """, nativeQuery = true)
    List<DeviceCheckStatistics> findAvailabilityBetween(
            @Param("from") Instant from,
            @Param("to") Instant to
    );

    Page<CheckResult> findByDevice_IdAndCheckedAtUtcBetween(
            UUID deviceId,
            Instant from,
            Instant to,
            Pageable pageable
    );
}
