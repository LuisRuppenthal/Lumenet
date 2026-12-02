package br.com.lumenet.log;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LogEventRepository extends JpaRepository<LogEvent, UUID> {
}
