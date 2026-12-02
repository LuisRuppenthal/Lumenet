package br.com.lumenet.log;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface LogEventRepository
        extends JpaRepository<LogEvent, UUID>, JpaSpecificationExecutor<LogEvent> {
}
