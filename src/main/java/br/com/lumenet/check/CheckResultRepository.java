package br.com.lumenet.check;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CheckResultRepository extends JpaRepository<CheckResult, UUID> {
}
