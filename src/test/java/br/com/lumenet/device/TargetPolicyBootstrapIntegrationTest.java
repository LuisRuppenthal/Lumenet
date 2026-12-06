package br.com.lumenet.device;

import java.util.List;

import br.com.lumenet.LumenetApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers(disabledWithoutDocker = true)
class TargetPolicyBootstrapIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void migratesBootstrapsAndPreservesPolicyAndAuditAcrossRestarts() {
        try (ConfigurableApplicationContext context = startApplicationContext(
                "192.0.2.15/24,2001:db8:1::abcd/120"
        )) {
            AllowedTargetCidrRepository cidrRepository =
                    context.getBean(AllowedTargetCidrRepository.class);
            TargetPolicyAuditRepository auditRepository =
                    context.getBean(TargetPolicyAuditRepository.class);
            TargetPolicyBootstrapRepository bootstrapRepository =
                    context.getBean(TargetPolicyBootstrapRepository.class);

            assertEquals(
                    List.of("192.0.2.0/24", "2001:db8:1:0:0:0:0:ab00/120"),
                    cidrRepository.findAll().stream()
                            .map(AllowedTargetCidr::getCidr)
                            .sorted()
                            .toList()
            );
            assertEquals(2, auditRepository.count());
            assertTrue(auditRepository.findAll().stream().allMatch(audit ->
                    audit.getAction() == TargetPolicyAuditAction.BOOTSTRAP
                            && "SYSTEM".equals(audit.getActor())
                            && audit.getChangedAtUtc() != null
            ));
            assertTrue(bootstrapRepository.findById(1).orElseThrow().isComplete());

            JdbcTemplate jdbcTemplate = context.getBean(JdbcTemplate.class);
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "UPDATE target_policy_audit SET actor = 'ADMIN' WHERE actor = 'SYSTEM'"
            ));
            assertThrows(DataAccessException.class, () -> jdbcTemplate.update(
                    "DELETE FROM target_policy_audit WHERE actor = 'SYSTEM'"
            ));
        }

        try (ConfigurableApplicationContext context = startApplicationContext(
                "198.51.100.0/24"
        )) {
            AllowedTargetCidrRepository cidrRepository =
                    context.getBean(AllowedTargetCidrRepository.class);
            TargetPolicyAuditRepository auditRepository =
                    context.getBean(TargetPolicyAuditRepository.class);

            assertEquals(2, cidrRepository.count());
            assertEquals(2, auditRepository.count());
            cidrRepository.deleteAll();
            cidrRepository.flush();
            assertEquals(0, cidrRepository.count());

            context.getBean(TargetPolicyBootstrapService.class).run(null);
            assertEquals(0, cidrRepository.count());
        }

        try (ConfigurableApplicationContext context = startApplicationContext(
                "203.0.113.0/24"
        )) {
            assertEquals(0, context.getBean(AllowedTargetCidrRepository.class).count());
            assertEquals(2, context.getBean(TargetPolicyAuditRepository.class).count());
            assertNotNull(context.getBean(TargetPolicyBootstrapRepository.class)
                    .findById(1).orElseThrow().getCompletedAtUtc());
        }
    }

    private ConfigurableApplicationContext startApplicationContext(String legacyCidrs) {
        return new SpringApplicationBuilder(LumenetApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + postgres.getJdbcUrl(),
                        "--spring.datasource.username=" + postgres.getUsername(),
                        "--spring.datasource.password=" + postgres.getPassword(),
                        "--lumenet.targets.allowed-cidrs=" + legacyCidrs,
                        "--lumenet.check.poll-milliseconds=3600000",
                        "--spring.main.lazy-initialization=true",
                        "--spring.main.banner-mode=off",
                        "--logging.level.root=ERROR"
                );
    }
}
