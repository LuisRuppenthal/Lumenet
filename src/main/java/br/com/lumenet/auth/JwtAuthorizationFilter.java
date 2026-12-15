package br.com.lumenet.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Optional;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

public class JwtAuthorizationFilter implements Filter {

    private static final String API_PREFIX = "/api/";
    private static final String LOGIN_PATH = "/api/auth/login";
    public static final String AUTHENTICATED_USERNAME_ATTRIBUTE =
            "br.com.lumenet.authenticatedUsername";
    public static final String AUTHENTICATED_ROLE_ATTRIBUTE =
            "br.com.lumenet.authenticatedRole";

    private final JwtTokenService jwtTokenService;
    private final ObjectMapper objectMapper;

    public JwtAuthorizationFilter(
            JwtTokenService jwtTokenService,
            ObjectMapper objectMapper
    ) {
        this.jwtTokenService = jwtTokenService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void doFilter(
            ServletRequest request,
            ServletResponse response,
            FilterChain chain
    ) throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;
        String path = applicationPath(httpRequest);

        if (!path.startsWith(API_PREFIX)
                || ("POST".equals(httpRequest.getMethod()) && LOGIN_PATH.equals(path))) {
            chain.doFilter(request, response);
            return;
        }

        Optional<JwtTokenService.TokenIdentity> identity =
                jwtTokenService.verifyToken(bearerToken(httpRequest));
        if (identity.isEmpty()) {
            writeProblem(httpResponse, HttpStatus.UNAUTHORIZED, "Token de acesso inválido ou ausente");
            return;
        }

        httpRequest.setAttribute(
                AUTHENTICATED_USERNAME_ATTRIBUTE,
                identity.get().username()
        );
        httpRequest.setAttribute(AUTHENTICATED_ROLE_ATTRIBUTE, identity.get().role());

        if (requiresAdmin(httpRequest.getMethod(), path)
                && identity.get().role() != AppUserRole.ADMIN) {
            writeProblem(httpResponse, HttpStatus.FORBIDDEN, "Perfil insuficiente para esta operação");
            return;
        }

        chain.doFilter(request, response);
    }

    private String applicationPath(HttpServletRequest request) {
        String requestUri = request.getRequestURI();
        String contextPath = request.getContextPath();
        return contextPath.isEmpty() ? requestUri : requestUri.substring(contextPath.length());
    }

    private String bearerToken(HttpServletRequest request) {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            return null;
        }
        return authorization.substring("Bearer ".length());
    }

    private boolean requiresAdmin(String method, String path) {
        boolean targetPolicyRoute = "/api/admin/target-cidrs".equals(path)
                || path.startsWith("/api/admin/target-cidrs/");
        boolean agentAdminRoute = "/api/admin/agents".equals(path)
                || path.startsWith("/api/admin/agents/");
        return targetPolicyRoute || agentAdminRoute
                || !("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method));
    }

    private void writeProblem(
            HttpServletResponse response,
            HttpStatus status,
            String detail
    ) throws IOException {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(
                Objects.requireNonNull(status),
                detail
        );
        problemDetail.setTitle(status == HttpStatus.UNAUTHORIZED
                ? "Não autorizado"
                : "Acesso negado");
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getOutputStream(), problemDetail);
    }
}
