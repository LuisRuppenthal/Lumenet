package br.com.lumenet.device;

import java.util.Objects;
import java.util.UUID;

import br.com.lumenet.auth.AppUserRole;
import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "lumenet.check.poll-milliseconds=3600000")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class TargetPolicyControllerIntegrationTest {

    @NonNull
    private static final MediaType JSON_MEDIA_TYPE =
            Objects.requireNonNull(MediaType.APPLICATION_JSON);

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    @NonNull
    private WebApplicationContext webApplicationContext;

    @Autowired
    private JwtTokenService jwtTokenService;

    @Autowired
    private AllowedTargetCidrRepository allowedTargetCidrRepository;

    @Autowired
    private TargetPolicyAuditRepository targetPolicyAuditRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void cleanCidrs() {
        allowedTargetCidrRepository.deleteAll();
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void listsAndAddsNormalizedIpv4AndIpv6CidrsWithPagedAudit() throws Exception {
        long auditCountBefore = targetPolicyAuditRepository.count();
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.15/24\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.cidr").value("192.0.2.0/24"))
                .andExpect(jsonPath("$.actor").value("integration-user"))
                .andExpect(jsonPath("$.createdAtUtc").exists());
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"2001:db8:4::beef/120\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.cidr")
                        .value("2001:db8:4:0:0:0:0:be00/120"));

        mockMvc.perform(get("/api/admin/target-cidrs")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").value(1))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].cidr").value("192.0.2.0/24"));
        mockMvc.perform(get("/api/admin/target-cidrs")
                        .param("page", "1")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").doesNotExist())
                .andExpect(jsonPath("$.items[0].cidr")
                        .value("2001:db8:4:0:0:0:0:be00/120"));

        mockMvc.perform(get("/api/admin/target-cidrs/audit")
                        .param("page", "0")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(auditCountBefore + 2))
                .andExpect(jsonPath("$.nextPage").value(1))
                .andExpect(jsonPath("$.items[0].action").value("ADD"))
                .andExpect(jsonPath("$.items[0].actor").value("integration-user"))
                .andExpect(jsonPath("$.items[0].changedAtUtc").exists());
    }

    @Test
    void rejectsInvalidDuplicateOversizedAndSecurityBlockedCidrs() throws Exception {
        long auditCountBefore = targetPolicyAuditRepository.count();
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"example.com/24\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/23\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.0.192/32\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"169.254.1.1/32\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.15/24\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/24\"}"))
                .andExpect(status().isConflict());
        mockMvc.perform(get("/api/admin/target-cidrs")
                        .param("page", "0")
                        .param("size", "1001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));

        org.junit.jupiter.api.Assertions.assertEquals(1, allowedTargetCidrRepository.count());
        org.junit.jupiter.api.Assertions.assertEquals(
                auditCountBefore + 1,
                targetPolicyAuditRepository.count()
        );
    }

    @Test
    void removesCidrAndAppendsAnImmutableAuditRecord() throws Exception {
        mockMvc.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"198.51.100.0/24\"}"))
                .andExpect(status().isCreated());
        AllowedTargetCidr saved = allowedTargetCidrRepository.findAll().getFirst();
        long auditCountAfterAddition = targetPolicyAuditRepository.count();

        mockMvc.perform(delete("/api/admin/target-cidrs/" + saved.getId()))
                .andExpect(status().isNoContent());

        org.junit.jupiter.api.Assertions.assertFalse(
                allowedTargetCidrRepository.existsById(saved.getId())
        );
        org.junit.jupiter.api.Assertions.assertEquals(
                auditCountAfterAddition + 1,
                targetPolicyAuditRepository.count()
        );
        org.junit.jupiter.api.Assertions.assertTrue(
                targetPolicyAuditRepository.findAll().stream().anyMatch(audit ->
                        saved.getCidr().equals(audit.getCidr())
                                && audit.getAction() == TargetPolicyAuditAction.REMOVE
                                && "integration-user".equals(audit.getActor())
                )
        );
        mockMvc.perform(delete(
                        "/api/admin/target-cidrs/audit/" + UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    void requiresAdminForEveryTargetPolicyRouteIncludingReads() throws Exception {
        MockMvc unauthenticated = JwtTestSupport.withoutToken(webApplicationContext);
        unauthenticated.perform(get("/api/admin/target-cidrs"))
                .andExpect(status().isUnauthorized());
        unauthenticated.perform(get("/api/admin/target-cidrs/audit"))
                .andExpect(status().isUnauthorized());
        unauthenticated.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/24\"}"))
                .andExpect(status().isUnauthorized());
        unauthenticated.perform(delete("/api/admin/target-cidrs/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized());

        MockMvc reader = JwtTestSupport.withRoleToken(
                webApplicationContext,
                jwtTokenService,
                AppUserRole.READER
        );
        reader.perform(get("/api/admin/target-cidrs"))
                .andExpect(status().isForbidden());
        reader.perform(get("/api/admin/target-cidrs/audit"))
                .andExpect(status().isForbidden());
        reader.perform(post("/api/admin/target-cidrs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"cidr\":\"192.0.2.0/24\"}"))
                .andExpect(status().isForbidden());
        reader.perform(delete("/api/admin/target-cidrs/" + UUID.randomUUID()))
                .andExpect(status().isForbidden());
    }
}
