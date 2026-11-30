package uk.gov.hmcts.reform.civil.setup;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import javax.net.ssl.HttpsURLConnection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

class CamundaHighLevelDataSetupAppTest {

    private static final String STAGING_URL =
        "https://civil-service-camunda-staging-aat.service.core-compute-aat.internal";

    @TempDir
    private Path workspace;

    @ParameterizedTest
    @CsvSource({
        STAGING_URL + ", true, true",
        STAGING_URL + ", false, false",
        "https://camunda.preview.platform.hmcts.net, true, false"
    })
    void appliesTemporaryTlsExceptionOnlyToAatStaging(String url, String staging, boolean exceptionExpected) throws Exception {
        var originalFactory = HttpsURLConnection.getDefaultSSLSocketFactory();
        var originalVerifier = HttpsURLConnection.getDefaultHostnameVerifier();

        try (var importers = mockConstruction(CamundaDefinitionImporter.class, (importer, context) ->
            doAnswer(invocation -> {
                assertThat(HttpsURLConnection.getDefaultSSLSocketFactory() != originalFactory).isEqualTo(exceptionExpected);
                assertThat(HttpsURLConnection.getDefaultHostnameVerifier() != originalVerifier).isEqualTo(exceptionExpected);
                if (exceptionExpected) {
                    assertThat(HttpsURLConnection.getDefaultHostnameVerifier().verify("staging", null)).isTrue();
                }
                return null;
            }).when(importer).importDefinitions())) {
            CamundaHighLevelDataSetupApp.run(new String[]{"aat"}, environment(url, staging), workspace);
            verify(importers.constructed().getFirst()).importDefinitions();
        }

        assertThat(HttpsURLConnection.getDefaultSSLSocketFactory()).isSameAs(originalFactory);
        assertThat(HttpsURLConnection.getDefaultHostnameVerifier()).isSameAs(originalVerifier);
    }

    @Test
    void mainLoadsConfigurationAndImportsDefinitions() throws Exception {
        Path currentWorkspace = Path.of(".").toAbsolutePath().normalize();
        var configuration = mock(CamundaImportConfiguration.class);
        try (var configs = mockStatic(CamundaImportConfiguration.class);
             var importers = mockConstruction(CamundaDefinitionImporter.class)) {
            configs.when(() -> CamundaImportConfiguration.fromEnvironment(System.getenv(), currentWorkspace))
                .thenReturn(configuration);

            CamundaHighLevelDataSetupApp.main(new String[0]);

            verify(importers.constructed().getFirst()).importDefinitions();
        }
    }

    @Test
    void restoresTlsDefaultsWhenStagingImportFails() throws Exception {
        var originalFactory = HttpsURLConnection.getDefaultSSLSocketFactory();
        var originalVerifier = HttpsURLConnection.getDefaultHostnameVerifier();

        try (var _ = mockConstruction(CamundaDefinitionImporter.class, (importer, context) ->
            doThrow(new IOException("upload failed")).when(importer).importDefinitions())) {
            assertThatThrownBy(() ->
                CamundaHighLevelDataSetupApp.run(new String[0], environment(STAGING_URL, "true"), workspace)
            ).isInstanceOf(IOException.class).hasMessage("upload failed");
        }

        assertThat(HttpsURLConnection.getDefaultSSLSocketFactory()).isSameAs(originalFactory);
        assertThat(HttpsURLConnection.getDefaultHostnameVerifier()).isSameAs(originalVerifier);
    }

    private static Map<String, String> environment(String url, String staging) {
        return Map.of(
            "CAMUNDA_BASE_URL", url,
            "S2S_URL_BASE", "http://s2s",
            "S2S_SECRET", "test-secret",
            "STAGING_HIGH_LEVEL_DATA_SETUP", staging
        );
    }
}
