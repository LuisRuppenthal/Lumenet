package br.com.lumenet.log;

import java.util.Objects;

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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class LogIngestionControllerIntegrationTest {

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

    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void cleanLogEvents() {
        jdbcTemplate.update("DELETE FROM log_event");
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void acceptsValidLinesRejectsInvalidOnesAndPersistsAcceptedEvents() throws Exception {
        mockMvc.perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {"lines":[
                                  {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"},
                                  {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-2","action":"EXECUTE","source_address":"192.0.2.2","destination_address":"198.51.100.2","destination_port":443,"protocol":"TCP"}
                                ]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected[0].lineNumber").value(2))
                .andExpect(jsonPath("$.rejected[0].reason")
                        .value("O campo action deve ser ALLOW, DENY ou DROP"));

        Integer persisted = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM log_event",
                Integer.class
        );
        org.junit.jupiter.api.Assertions.assertEquals(1, persisted);
    }

    @Test
    void returnsBadRequestWhenBatchHasMoreThan500Lines() throws Exception {
        String line = """
                {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"}
                """.strip();
        String body = "{\"lines\":[" + (line + ",").repeat(500) + line + "]}";

        mockMvc.perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("O lote de logs não pode exceder 500 linhas"));
    }

    @Test
    void requiresAdministratorRoleToIngestLogs() throws Exception {
        JwtTestSupport.withRoleToken(webApplicationContext, jwtTokenService, AppUserRole.READER)
                .perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("{\"lines\":[]}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void returnsPayloadTooLargeWhenBatchExceeds256Kilobytes() throws Exception {
        String body = "{\"lines\":[],\"padding\":\""
                + "x".repeat(256 * 1024)
                + "\"}";

        mockMvc.perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(body))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.detail").value("O lote de logs excede 256 KB"));
    }
}
