#!/usr/bin/env bash
set -euo pipefail

host=civil-service-camunda-staging-aat.service.core-compute-aat.internal
java_bin=/usr/lib/jvm/temurin-25-jdk-amd64/bin/java
scratch=$(mktemp -d)
trap 'find "$scratch" -maxdepth 1 -type f -delete; rmdir "$scratch"' EXIT

printf 'AAT TLS probe using '
"$java_bin" -version 2>&1 | head -n 1
timeout 20 openssl s_client -connect "$host:443" -servername "$host" -showcerts \
  -verify_hostname "$host" </dev/null > "$scratch/handshake" 2>&1 || true
awk '/-----BEGIN CERTIFICATE-----/{copy=1} copy{print} /-----END CERTIFICATE-----/{copy=0}' \
  "$scratch/handshake" > "$scratch/chain.pem"
grep -E 'Verify return code|verify error|Verification error' "$scratch/handshake" || true
test -s "$scratch/chain.pem"

cat > "$scratch/TlsProbe.java" <<'JAVA'
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

class TlsProbe {
    public static void main(String[] args) throws Exception {
        String host = args[0];
        List<X509Certificate> chain;
        try (InputStream input = Files.newInputStream(Path.of(args[1]))) {
            chain = CertificateFactory.getInstance("X.509").generateCertificates(input).stream()
                .map(X509Certificate.class::cast).toList();
        }
        System.out.println("Certificates offered by server: " + chain.size());
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null);
        X509Certificate[] trusted = Arrays.stream(factory.getTrustManagers())
            .filter(X509TrustManager.class::isInstance).map(X509TrustManager.class::cast)
            .findFirst().orElseThrow().getAcceptedIssuers();
        for (X509Certificate cert : chain) {
            var issuer = cert.getIssuerX500Principal();
            System.out.println("Subject: " + cert.getSubjectX500Principal());
            System.out.println("Issuer: " + issuer);
            System.out.println("Subject alternative names: " + cert.getSubjectAlternativeNames());
            System.out.println("Valid until: " + cert.getNotAfter());
            System.out.println("Issuer subject in Java truststore: " + Arrays.stream(trusted)
                .anyMatch(anchor -> issuer.equals(anchor.getSubjectX500Principal())));
            System.out.println("Truststore contains this certificate: " + Arrays.asList(trusted).contains(cert));
        }
        System.out.println("Java truststore override: " + System.getProperty("javax.net.ssl.trustStore", "none"));
        var socketFactory = SSLContext.getDefault().getSocketFactory();
        try (var connection = new java.net.Socket()) {
            connection.connect(new InetSocketAddress(host, 443), 10000);
            try (var socket = (SSLSocket) socketFactory.createSocket(connection, host, 443, true)) {
                socket.setSoTimeout(10000);
                var parameters = socket.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                socket.startHandshake();
                System.out.println("Java TLS result: PASS");
            }
        } catch (javax.net.ssl.SSLException e) {
            System.out.println("Java TLS result: FAIL: " + e.getMessage());
        }
    }
}
JAVA

"$java_bin" "$scratch/TlsProbe.java" "$host" "$scratch/chain.pem"
