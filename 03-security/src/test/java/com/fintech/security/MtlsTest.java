package com.fintech.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.net.ssl.*;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.file.Path;
import java.security.KeyStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real TLS handshake on a random port with {@code server.ssl.client-auth=need}:
 * <ul>
 *   <li>trusted client cert -> 200 and the CN becomes the Spring Security principal</li>
 *   <li>no client cert -> handshake fails (never even reaches the servlet)</li>
 *   <li>cert from an unknown CA -> handshake fails</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class MtlsTest {

    static TestCertificates.Pki pki;

    @DynamicPropertySource
    static void tls(DynamicPropertyRegistry r) throws Exception {
        pki = TestCertificates.generate();
        String pwd = new String(pki.password());
        r.add("server.ssl.enabled", () -> "true");
        r.add("server.ssl.key-store", () -> pki.serverKeyStore().toUri().toString());
        r.add("server.ssl.key-store-password", () -> pwd);
        r.add("server.ssl.key-store-type", () -> "PKCS12");
        r.add("server.ssl.trust-store", () -> pki.trustStore().toUri().toString());
        r.add("server.ssl.trust-store-password", () -> pwd);
        r.add("server.ssl.trust-store-type", () -> "PKCS12");
        r.add("server.ssl.client-auth", () -> "need");
    }

    @LocalServerPort int port;

    @Test
    void trustedClientCertificateIsAuthenticatedByCn() throws Exception {
        HttpsURLConnection conn = open("/api/mtls/whoami", sslContext(pki.clientKeyStore()));
        assertThat(conn.getResponseCode()).isEqualTo(200);
        String body = new String(conn.getInputStream().readAllBytes());
        assertThat(body).contains("\"principal\":\"settlement-service\"").contains("ROLE_SERVICE");
    }

    @Test
    void noClientCertificateFailsHandshake() throws Exception {
        HttpsURLConnection conn = open("/api/mtls/whoami", sslContext(null));
        assertThatThrownBy(conn::getResponseCode).isInstanceOfAny(SSLHandshakeException.class, SSLException.class, IOException.class);
    }

    @Test
    void certificateFromUnknownCaFailsHandshake() throws Exception {
        HttpsURLConnection conn = open("/api/mtls/whoami", sslContext(pki.strangerKeyStore()));
        assertThatThrownBy(conn::getResponseCode).isInstanceOfAny(SSLHandshakeException.class, SSLException.class, IOException.class);
    }

    private HttpsURLConnection open(String path, SSLContext ctx) throws IOException {
        HttpsURLConnection conn = (HttpsURLConnection) new URL("https://localhost:" + port + path).openConnection();
        conn.setSSLSocketFactory(ctx.getSocketFactory());
        conn.setHostnameVerifier((h, s) -> true); // CN=localhost without SAN; fine for a test
        return conn;
    }

    private SSLContext sslContext(Path clientKeyStore) throws Exception {
        KeyManager[] kms = null;
        if (clientKeyStore != null) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (var in = new FileInputStream(clientKeyStore.toFile())) { ks.load(in, pki.password()); }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(ks, pki.password());
            kms = kmf.getKeyManagers();
        }
        KeyStore ts = KeyStore.getInstance("PKCS12");
        try (var in = new FileInputStream(pki.trustStore().toFile())) { ts.load(in, pki.password()); }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ts);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kms, tmf.getTrustManagers(), null);
        return ctx;
    }
}
