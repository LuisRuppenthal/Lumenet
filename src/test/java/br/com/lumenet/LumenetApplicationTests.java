package br.com.lumenet;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LumenetApplicationTests {

    @Test
    void applicationIsAResolvableSpringBootEntryPoint() {
        SpringBootApplication annotation =
                LumenetApplication.class.getAnnotation(SpringBootApplication.class);

        assertNotNull(annotation);
        assertTrue(LumenetApplication.class.getDeclaredConstructors().length > 0);
    }
}
