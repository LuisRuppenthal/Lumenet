package br.com.lumenet.auth;

import jakarta.servlet.Filter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.lang.NonNull;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

public final class JwtTestSupport {

    private JwtTestSupport() {
    }

    public static MockMvc withAdminToken(
            @NonNull WebApplicationContext context,
            JwtTokenService jwtTokenService
    ) {
        return withRoleToken(context, jwtTokenService, AppUserRole.ADMIN);
    }

    public static MockMvc withRoleToken(
            @NonNull WebApplicationContext context,
            JwtTokenService jwtTokenService,
            AppUserRole role
    ) {
        String token = jwtTokenService.issueToken(new AppUser("integration-user", "unused", role));
        return MockMvcBuilders.webAppContextSetup(context)
                .addFilters(authorizationFilter(context))
                .defaultRequest(get("/")
                        .header("Authorization", "Bearer " + token))
                .build();
    }

    public static MockMvc withoutToken(@NonNull WebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context)
                .addFilters(authorizationFilter(context))
                .build();
    }

    private static Filter authorizationFilter(@NonNull WebApplicationContext context) {
        Object registrationBean = context.getBean("jwtAuthorizationFilter");
        if (registrationBean instanceof FilterRegistrationBean<?> registration
                && registration.getFilter() instanceof Filter filter) {
            return filter;
        }
        throw new IllegalStateException("O filtro JWT não está registrado no contexto de teste");
    }
}
