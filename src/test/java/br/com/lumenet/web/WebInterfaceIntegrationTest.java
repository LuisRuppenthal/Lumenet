package br.com.lumenet.web;

import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "lumenet.auth.jwt-secret=test-secret-with-at-least-32-bytes-long",
        "lumenet.auth.users[0].username=web-admin",
        "lumenet.auth.users[0].password=web-admin-secret",
        "lumenet.auth.users[0].role=ADMIN",
        "lumenet.check.poll-milliseconds=3600000"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class WebInterfaceIntegrationTest {

    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'self'; script-src 'self'; style-src 'self'; "
                    + "img-src 'self'; connect-src 'self'; "
                    + "frame-ancestors 'none'; base-uri 'none'; form-action 'self'";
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
    private MockMvc mockMvc;

    @Test
    void servesLoginAssetsWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("index.html"));

        mockMvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "/js/login.js"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "target-policy-nav-button"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "target-cidr-form"
                )));
        mockMvc.perform(get("/index.html"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "device-form-title"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "device-cidr-groups"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "availability-groups"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Disponibilidade legada por dispositivo"
                )))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "incident-denials-groups"
                )));

        mockMvc.perform(get("/css/app.css"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"));

        mockMvc.perform(get("/js/api.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/login.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/devices.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/incidents.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/dashboard.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/render.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
        mockMvc.perform(get("/js/target-policy.js"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(
                        "text/javascript"
                ));
    }

    @Test
    void appliesSecurityHeadersToInterfaceResponses() throws Exception {
        for (String path : List.of(
                "/", "/index.html", "/css/app.css", "/js/api.js", "/js/login.js",
                "/js/devices.js", "/js/incidents.js", "/js/dashboard.js",
                "/js/render.js", "/js/target-policy.js"
        )) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(header().string(
                            "Content-Security-Policy",
                            CONTENT_SECURITY_POLICY
                    ))
                    .andExpect(header().string(
                            "X-Content-Type-Options",
                            "nosniff"
                    ))
                    .andExpect(header().string(
                            "Referrer-Policy",
                            "no-referrer"
                    ));
        }
    }

    @Test
    void keepsApiProtectedAndAllowsAuthenticatedLogin() throws Exception {
        mockMvc.perform(get("/api/devices"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(
                        "Token de acesso inválido ou ausente"
                ));
        mockMvc.perform(get("/api/incidents").param("status", "OPEN"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(
                        "Token de acesso inválido ou ausente"
                ));

        String response = mockMvc.perform(post("/api/auth/login")
                        .contentType(JSON_MEDIA_TYPE)
                        .content("""
                                {"username":"web-admin","password":"web-admin-secret"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(response)
                .get("accessToken")
                .asText();

        mockMvc.perform(get("/api/devices")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }
}
