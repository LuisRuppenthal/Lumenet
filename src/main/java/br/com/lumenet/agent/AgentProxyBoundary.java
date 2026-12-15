package br.com.lumenet.agent;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Isolates the reserved agent namespace on a dedicated, mutually authenticated
 * TLS connector. It does not authenticate agents or enable any agent route.
 */
final class AgentProxyBoundary implements Filter {

    static final String PREFIX = "/agent-channel";
    private static final String PEER_CERTIFICATE = "jakarta.servlet.request.X509Certificate";

    private final int proxyPort;
    private final byte[] proxyCertificateHash;

    AgentProxyBoundary(int proxyPort, String certificateHash) {
        this.proxyPort = proxyPort;
        if (proxyPort == 0) {
            this.proxyCertificateHash = null;
        } else {
            if (proxyPort < 1 || proxyPort > 65535 || certificateHash == null
                    || !certificateHash.matches("(?i)[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Configuração da fronteira do proxy inválida");
            }
            this.proxyCertificateHash = HexFormat.of().parseHex(certificateHash);
        }
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest http = (HttpServletRequest) request;
        HttpServletResponse output = (HttpServletResponse) response;
        String path = http.getServletPath();
        String uri = http.getRequestURI();
        Object includedPath = http.getAttribute("jakarta.servlet.include.servlet_path");
        boolean agentPath = isAgentPath(path) || isAgentPath(uri)
                || includedPath instanceof String included && isAgentPath(included);
        boolean proxyConnector = proxyPort != 0 && http.getLocalPort() == proxyPort;

        if (proxyConnector) {
            if (http.getDispatcherType() != DispatcherType.REQUEST
                    || !agentPath || !uri.equals(http.getContextPath() + path) || !safePath(path)
                    || !authenticatedProxy(http)) {
                output.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
        } else if (agentPath) {
            output.setStatus(HttpServletResponse.SC_NOT_FOUND);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean authenticatedProxy(HttpServletRequest request) {
        if (!request.isSecure()) {
            return false;
        }
        Object attribute = request.getAttribute(PEER_CERTIFICATE);
        if (!(attribute instanceof X509Certificate[] certificates) || certificates.length == 0) {
            return false;
        }
        try {
            certificates[0].checkValidity();
            return MessageDigest.isEqual(proxyCertificateHash,
                    MessageDigest.getInstance("SHA-256").digest(certificates[0].getEncoded()));
        } catch (CertificateException | java.security.NoSuchAlgorithmException exception) {
            return false;
        }
    }

    private static boolean isAgentPath(String path) {
        return path != null && (path.equals(PREFIX) || path.startsWith(PREFIX + "/"));
    }

    private static boolean safePath(String path) {
        return path != null && isAgentPath(path) && !path.contains("%") && !path.contains(";")
                && !path.contains("\\") && !path.contains("//")
                && !path.contains("/./") && !path.contains("/../")
                && !path.endsWith("/.") && !path.endsWith("/..");
    }
}
