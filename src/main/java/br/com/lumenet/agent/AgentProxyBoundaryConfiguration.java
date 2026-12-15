package br.com.lumenet.agent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;

import jakarta.servlet.DispatcherType;
import org.apache.catalina.connector.Connector;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;

@Configuration
class AgentProxyBoundaryConfiguration {

    @Bean
    AgentProxySettings agentProxySettings(Environment environment) {
        if (!environment.getProperty("lumenet.agent.proxy.enabled", Boolean.class, false)) {
            return new AgentProxySettings(0, null, null, null, null, null, null);
        }
        int port = environment.getRequiredProperty("lumenet.agent.proxy.backend-port", Integer.class);
        int webPort = environment.getProperty("server.port", Integer.class, 8080);
        String hash = environment.getRequiredProperty("lumenet.agent.proxy.certificate-sha256");
        String keyStore = requiredFile(environment, "lumenet.agent.proxy.backend-keystore");
        String keyPassword = environment.getRequiredProperty("lumenet.agent.proxy.backend-keystore-password");
        String trustStore = requiredFile(environment, "lumenet.agent.proxy.backend-truststore");
        String trustPassword = environment.getRequiredProperty("lumenet.agent.proxy.backend-truststore-password");
        if (port < 1 || port > 65535 || port == webPort || keyPassword.isEmpty() || trustPassword.isEmpty()) {
            throw new IllegalArgumentException("Configuração da fronteira do proxy inválida");
        }
        new AgentProxyBoundary(port, hash);
        return new AgentProxySettings(port, hash, keyStore, keyPassword, trustStore, trustPassword, "PKCS12");
    }

    private static String requiredFile(Environment environment, String name) {
        String value = environment.getRequiredProperty(name);
        if (!Files.isRegularFile(Path.of(value)) || !Files.isReadable(Path.of(value))) {
            throw new IllegalArgumentException("Arquivo da fronteira do proxy indisponível: " + name);
        }
        return value;
    }

    @Bean
    FilterRegistrationBean<AgentProxyBoundary> agentProxyBoundary(AgentProxySettings settings) {
        var registration = new FilterRegistrationBean<>(
                new AgentProxyBoundary(settings.port(), settings.certificateHash()));
        registration.addUrlPatterns("/*");
        registration.setDispatcherTypes(EnumSet.allOf(DispatcherType.class));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> agentProxyConnector(AgentProxySettings settings) {
        return factory -> {
            if (settings.port() != 0) {
                factory.addAdditionalTomcatConnectors(connector(settings));
            }
        };
    }

    static Connector connector(AgentProxySettings settings) {
        Connector connector = new Connector();
        connector.setPort(settings.port());
        connector.setScheme("https");
        connector.setSecure(true);
        if (!connector.setProperty("address", "127.0.0.1")
                || !connector.setProperty("SSLEnabled", "true")) {
            throw new IllegalStateException("Não foi possível configurar TLS local para o proxy");
        }
        SSLHostConfig host = new SSLHostConfig();
        host.setProtocols("TLSv1.2,TLSv1.3");
        host.setCertificateVerification("required");
        host.setTruststoreFile(settings.trustStore());
        host.setTruststorePassword(settings.trustPassword());
        host.setTruststoreType(settings.storeType());
        SSLHostConfigCertificate certificate = new SSLHostConfigCertificate(
                host, SSLHostConfigCertificate.Type.UNDEFINED);
        certificate.setCertificateKeystoreFile(settings.keyStore());
        certificate.setCertificateKeystorePassword(settings.keyPassword());
        certificate.setCertificateKeystoreType(settings.storeType());
        host.addCertificate(certificate);
        connector.addSslHostConfig(host);
        return connector;
    }

    record AgentProxySettings(int port, String certificateHash, String keyStore, String keyPassword,
                              String trustStore, String trustPassword, String storeType) {
        @Override
        public String toString() {
            return "AgentProxySettings[port=" + port + ", configurações TLS protegidas]";
        }
    }
}
