package br.com.lumenet.device;

import java.util.Arrays;
import java.util.Locale;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
public class AllowedTargetPolicyConfiguration {

    @Bean
    AllowedTargetPolicy allowedTargetPolicy(
            Environment environment,
            AllowedTargetCidrRepository allowedTargetCidrRepository
    ) {
        boolean allowLoopback = Arrays.stream(environment.getActiveProfiles())
                .map(profile -> profile.toLowerCase(Locale.ROOT))
                .anyMatch(profile -> profile.equals("dev") || profile.equals("development"));
        return new AllowedTargetPolicy(allowedTargetCidrRepository, allowLoopback);
    }
}
