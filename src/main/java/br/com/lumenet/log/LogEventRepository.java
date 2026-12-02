package br.com.lumenet.log;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LogEventRepository
        extends JpaRepository<LogEvent, UUID>, JpaSpecificationExecutor<LogEvent> {

    Page<LogEvent> findByEventTimeUtcBetween(
            Instant from,
            Instant to,
            Pageable pageable
    );
}
