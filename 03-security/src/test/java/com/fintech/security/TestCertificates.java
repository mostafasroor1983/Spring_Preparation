package com.fintech.security;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.FileOutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

/**
 * Generates a throw-away PKI for the mTLS test: CA -> server cert (CN=localhost) and CA -> client cert
 * (CN=settlement-service). Everything lives in a temp dir and is never committed.
 */
final class TestCertificates {

    record Pki(Path serverKeyStore, Path trustStore, Path clientKeyStore, Path strangerKeyStore, char[] password) {}

    static Pki generate() throws Exception {
        Security.addProvider(new BouncyCastleProvider());
        char[] pwd = "test-only".toCharArray();
        Path dir = Files.createTempDirectory("mtls");

        KeyPair caKey = rsa();
        X509Certificate ca = cert("CN=Test CA", caKey.getPublic(), "CN=Test CA", caKey.getPrivate(), true);

        KeyPair serverKey = rsa();
        X509Certificate server = cert("CN=localhost", serverKey.getPublic(), "CN=Test CA", caKey.getPrivate(), false);

        KeyPair clientKey = rsa();
        X509Certificate client = cert("CN=settlement-service", clientKey.getPublic(), "CN=Test CA", caKey.getPrivate(), false);

        // A client whose cert is signed by a different CA: must be rejected by the server.
        KeyPair otherCaKey = rsa();
        X509Certificate otherCa = cert("CN=Other CA", otherCaKey.getPublic(), "CN=Other CA", otherCaKey.getPrivate(), true);
        KeyPair strangerKey = rsa();
        X509Certificate stranger = cert("CN=settlement-service", strangerKey.getPublic(), "CN=Other CA", otherCaKey.getPrivate(), false);

        Path serverKs = dir.resolve("server.p12");
        Path trustKs = dir.resolve("truststore.p12");
        Path clientKs = dir.resolve("client.p12");
        Path strangerKs = dir.resolve("stranger.p12");

        KeyStore s = KeyStore.getInstance("PKCS12");
        s.load(null, null);
        s.setKeyEntry("server", serverKey.getPrivate(), pwd, new java.security.cert.Certificate[]{server, ca});
        try (var out = new FileOutputStream(serverKs.toFile())) { s.store(out, pwd); }

        KeyStore t = KeyStore.getInstance("PKCS12");
        t.load(null, null);
        t.setCertificateEntry("ca", ca);
        try (var out = new FileOutputStream(trustKs.toFile())) { t.store(out, pwd); }

        KeyStore c = KeyStore.getInstance("PKCS12");
        c.load(null, null);
        c.setKeyEntry("client", clientKey.getPrivate(), pwd, new java.security.cert.Certificate[]{client, ca});
        try (var out = new FileOutputStream(clientKs.toFile())) { c.store(out, pwd); }

        KeyStore st = KeyStore.getInstance("PKCS12");
        st.load(null, null);
        st.setKeyEntry("client", strangerKey.getPrivate(), pwd, new java.security.cert.Certificate[]{stranger, otherCa});
        try (var out = new FileOutputStream(strangerKs.toFile())) { st.store(out, pwd); }

        return new Pki(serverKs, trustKs, clientKs, strangerKs, pwd);
    }

    private static KeyPair rsa() throws NoSuchAlgorithmException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    private static X509Certificate cert(String subject, PublicKey subjectKey, String issuer, PrivateKey issuerKey, boolean isCa) throws Exception {
        Instant now = Instant.now();
        X509v3CertificateBuilder b = new JcaX509v3CertificateBuilder(
                new X500Name(issuer), BigInteger.valueOf(now.toEpochMilli()), Date.from(now.minus(1, ChronoUnit.HOURS)),
                Date.from(now.plus(1, ChronoUnit.DAYS)), new X500Name(subject), subjectKey);
        b.addExtension(Extension.basicConstraints, true, new BasicConstraints(isCa));
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(issuerKey);
        return new JcaX509CertificateConverter().setProvider("BC").getCertificate(b.build(signer));
    }
}
