package br.com.lumenet.auth;

import java.util.Objects;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtAuthorizationFilterTest {

    private static final String TEST_SECRET =
            "test-secret-with-at-least-32-bytes-long";

    private JwtTokenService jwtTokenService;
    private JwtAuthorizationFilter filter;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        jwtTokenService = new JwtTokenService(objectMapper, TEST_SECRET);
        filter = new JwtAuthorizationFilter(jwtTokenService, objectMapper);
    }

    @Test
    void rejectsProtectedRouteWithoutToken() throws Exception {
        FilterResult result = invoke("GET", "/api/devices", null);

        assertEquals(401, result.response().getStatus());
        assertFalse(result.chainReached());
    }

    @Test
    void allowsReaderToConsultAndRejectsDeviceChangesAndLogIngestion() throws Exception {
        String readerToken = tokenFor(AppUserRole.READER);

        FilterResult read = invoke("GET", "/api/logs", readerToken);
        FilterResult changeDevice = invoke("PUT", "/api/devices/1", readerToken);
        FilterResult ingestLogs = invoke("POST", "/api/logs", readerToken);

        assertEquals(200, read.response().getStatus());
        assertTrue(read.chainReached());
        assertEquals(403, changeDevice.response().getStatus());
        assertFalse(changeDevice.chainReached());
        assertEquals(403, ingestLogs.response().getStatus());
        assertFalse(ingestLogs.chainReached());
    }

    @Test
    void allowsAdministratorToChangeDevicesAndIngestLogs() throws Exception {
        String adminToken = tokenFor(AppUserRole.ADMIN);

        FilterResult changeDevice = invoke("POST", "/api/devices", adminToken);
        FilterResult ingestLogs = invoke("POST", "/api/logs", adminToken);

        assertEquals(200, changeDevice.response().getStatus());
        assertTrue(changeDevice.chainReached());
        assertEquals(200, ingestLogs.response().getStatus());
        assertTrue(ingestLogs.chainReached());
    }

    @Test
    void allowsLoginWithoutTokenAndRejectsInvalidToken() throws Exception {
        FilterResult login = invoke("POST", "/api/auth/login", null);
        FilterResult invalidToken = invoke("GET", "/api/devices", "invalid-token");

        assertEquals(200, login.response().getStatus());
        assertTrue(login.chainReached());
        assertEquals(401, invalidToken.response().getStatus());
        assertFalse(invalidToken.chainReached());
    }

    private String tokenFor(AppUserRole role) {
        return jwtTokenService.issueToken(new AppUser("test-user", "hash", role));
    }

    private FilterResult invoke(String method, String path, String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod(method);
        request.setRequestURI(path);
        request.setServletPath(Objects.requireNonNull(path));
        if (token != null) {
            request.addHeader("Authorization", "Bearer " + token);
        }

        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean[] chainReached = {false};
        FilterChain chain = (filteredRequest, filteredResponse) -> chainReached[0] = true;
        filter.doFilter(request, response, chain);
        return new FilterResult(response, chainReached[0]);
    }

    private record FilterResult(MockHttpServletResponse response, boolean chainReached) {
    }
}
