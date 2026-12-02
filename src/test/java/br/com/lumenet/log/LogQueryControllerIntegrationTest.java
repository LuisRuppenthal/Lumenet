package br.com.lumenet.log;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import br.com.lumenet.auth.JwtTestSupport;
import br.com.lumenet.auth.JwtTokenService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.NonNull;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "lumenet.check.poll-milliseconds=3600000")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class LogQueryControllerIntegrationTest {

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

    @Autowired
    private LogEventRepository logEventRepository;

    @BeforeEach
    void cleanLogEvents() {
        jdbcTemplate.update("DELETE FROM log_event");
        mockMvc = JwtTestSupport.withAdminToken(webApplicationContext, jwtTokenService);
    }

    @Test
    void filtersBySourceActionDestinationPortAndInclusivePeriod() throws Exception {
        Instant from = Instant.parse("2026-01-01T12:00:00Z");
        logEventRepository.saveAllAndFlush(Objects.requireNonNull(List.of(
                log("router-a", LogAction.DENY, 443, from),
                log("router-a", LogAction.ALLOW, 443, from.plusSeconds(1)),
                log("router-a", LogAction.DENY, 80, from.plusSeconds(2)),
                log("router-b", LogAction.DENY, 443, from.plusSeconds(2)),
                log("router-a", LogAction.DENY, 443, from.plusSeconds(3)),
                log("router-a", LogAction.DENY, 443, from.plusSeconds(4))
        )));

        mockMvc.perform(get("/api/logs")
                        .param("sourceHost", "router-a")
                        .param("action", "DENY")
                        .param("dstPort", "443")
                        .param("from", from.toString())
                        .param("to", from.plusSeconds(3).toString())
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].sourceHost").value("router-a"))
                .andExpect(jsonPath("$.items[0].action").value("DENY"))
                .andExpect(jsonPath("$.items[0].dstPort").value(443))
                .andExpect(jsonPath("$.items[0].eventTimeUtc")
                        .value(from.plusSeconds(3).toString()))
                .andExpect(jsonPath("$.items[1].eventTimeUtc").value(from.toString()))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.nextPage").doesNotExist());
    }

    @Test
    void usesDefaultPageSizeAndRejectsPageSizeAbove1000() throws Exception {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        List<LogEvent> events = new ArrayList<>();
        for (int index = 0; index < 101; index++) {
            events.add(log("router-a", LogAction.ALLOW, 443, from.plusSeconds(index)));
        }
        logEventRepository.saveAllAndFlush(events);

        mockMvc.perform(get("/api/logs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(100))
                .andExpect(jsonPath("$.items[0].eventTimeUtc")
                        .value(from.plusSeconds(100).toString()))
                .andExpect(jsonPath("$.total").value(101))
                .andExpect(jsonPath("$.nextPage").value(1));

        mockMvc.perform(get("/api/logs").param("size", "1001"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Dados inválidos"));
    }

    private LogEvent log(String sourceHost, LogAction action, int dstPort, Instant eventTime) {
        return new LogEvent(
                eventTime,
                sourceHost,
                action,
                "192.0.2.1",
                "198.51.100.1",
                dstPort,
                LogProtocol.TCP,
                "{}"
        );
    }
}
