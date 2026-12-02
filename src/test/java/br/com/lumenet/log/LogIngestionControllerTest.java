package br.com.lumenet.log;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.mock;

class LogIngestionControllerTest {

    @NonNull
    private static final MediaType JSON_MEDIA_TYPE =
            Objects.requireNonNull(MediaType.APPLICATION_JSON);

    private final LogEventRepository repository = mock(LogEventRepository.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        LogService service = new LogService(
                new LogLineParser(),
                repository
        );
        mockMvc = MockMvcBuilders
                .standaloneSetup(new LogIngestionController(service))
                .setControllerAdvice(new LogIngestionExceptionHandler())
                .build();
    }

    @Test
    void returnsAcceptedCountAndIndividualLineErrors() throws Exception {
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
    }

    @Test
    void returnsBadRequestForMoreThan500Lines() throws Exception {
        String body = "{\"lines\":[" + (validLine() + ",").repeat(500) + validLine() + "]}";

        mockMvc.perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail")
                        .value("O lote de logs não pode exceder 500 linhas"));
    }

    @Test
    void returnsPayloadTooLargeForMoreThan256Kilobytes() throws Exception {
        String body = "{\"lines\":[],\"padding\":\""
                + "x".repeat(256 * 1024)
                + "\"}";

        mockMvc.perform(post("/api/logs")
                        .contentType(JSON_MEDIA_TYPE)
                        .content(Objects.requireNonNull(body.getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.detail").value("O lote de logs excede 256 KB"));
    }

    private String validLine() {
        return """
                {"timestamp":"2026-01-01T12:00:00Z","source_device":"router-1","action":"DENY","source_address":"192.0.2.1","destination_address":"198.51.100.1","destination_port":443,"protocol":"TCP"}
                """.strip();
    }
}
