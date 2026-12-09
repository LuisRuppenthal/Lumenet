package br.com.lumenet.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SecurityHeadersFilterTest {

    @Test
    void setsSecurityHeadersAndContinuesTheFilterChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        new SecurityHeadersFilter().doFilter(request, response, chain);

        assertEquals(
                "default-src 'self'; script-src 'self'; style-src 'self'; "
                        + "img-src 'self'; connect-src 'self'; "
                        + "frame-ancestors 'none'; base-uri 'none'; form-action 'self'",
                response.getHeader("Content-Security-Policy")
        );
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"));
        assertEquals("no-cache, must-revalidate", response.getHeader("Cache-Control"));
        assertNotNull(chain.getRequest());
    }

    @Test
    void marksStaticAssetsForRevalidation() throws Exception {
        for (String path : new String[] {
                "/index.html",
                "/js/devices.js",
                "/css/app.css"
        }) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
            MockHttpServletResponse response = new MockHttpServletResponse();

            new SecurityHeadersFilter().doFilter(
                    request,
                    response,
                    new MockFilterChain()
            );

            assertEquals(
                    "no-cache, must-revalidate",
                    response.getHeader("Cache-Control")
            );
        }
    }
}
