package uk.gov.hmcts.reform.civil.setup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Map;

public final class CamundaHighLevelDataSetupApp {

    private static final Logger logger = LoggerFactory.getLogger(CamundaHighLevelDataSetupApp.class);

    private static final String AAT_STAGING_CAMUNDA =
        "https://civil-service-camunda-staging-aat.service.core-compute-aat.internal";

    private CamundaHighLevelDataSetupApp() {
    }

    public static void main(String[] args) throws IOException, GeneralSecurityException {
        run(args, System.getenv(), Path.of(".").toAbsolutePath().normalize());
    }

    static void run(String[] args, Map<String, String> environment, Path workspace) throws IOException, GeneralSecurityException {
        CamundaImportConfiguration configuration = CamundaImportConfiguration.fromEnvironment(environment, workspace);

        logger.info(
            "Running Camunda high level data setup for {} against {}",
            args.length > 0 ? args[0] : "unspecified",
            configuration.getCamundaBaseUrl()
        );

        if ("true".equals(environment.get("STAGING_HIGH_LEVEL_DATA_SETUP"))
            && AAT_STAGING_CAMUNDA.equals(configuration.getCamundaBaseUrl())) {
            importWithTemporaryAatTlsException(configuration);
        } else {
            new CamundaDefinitionImporter(configuration).importDefinitions();
        }
    }

    private static void importWithTemporaryAatTlsException(CamundaImportConfiguration configuration) throws IOException, GeneralSecurityException {
        var previousSocketFactory = HttpsURLConnection.getDefaultSSLSocketFactory();
        var previousHostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier();
        try {
            configureRelaxedSsl();
            new CamundaDefinitionImporter(configuration).importDefinitions();
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(previousSocketFactory);
            HttpsURLConnection.setDefaultHostnameVerifier(previousHostnameVerifier);
        }
    }

    // Temporary exception for AAT staging only. Remove when DTSPO-36855 is resolved.
    @SuppressWarnings({"java:S4830", "java:S5527"})
    private static void configureRelaxedSsl() throws GeneralSecurityException {
        TrustManager[] trustAllManagers = {
            new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                    // Temporary exception for the staging import process.
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                    // AAT staging serves a self-signed certificate.
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }
        };

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, trustAllManagers, new SecureRandom());
        HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.getSocketFactory());

        HostnameVerifier allowAnyHostname = (hostname, session) -> true;
        HttpsURLConnection.setDefaultHostnameVerifier(allowAnyHostname);
    }
}
