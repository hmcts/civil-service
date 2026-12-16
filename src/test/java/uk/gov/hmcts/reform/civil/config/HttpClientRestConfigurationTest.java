package uk.gov.hmcts.reform.civil.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import uk.gov.hmcts.reform.document.DocumentManagementClientAutoConfiguration;
import uk.gov.hmcts.reform.document.DocumentUploadClientApi;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HttpClientRestConfigurationTest {

    @Test
    void shouldCreateRestTemplate() {
        HttpClientRestConfiguration configuration = new HttpClientRestConfiguration();
        RestTemplate restTemplate = configuration.restTemplate();
        assertThat(restTemplate).isNotNull();
        assertThat(restTemplate.getRequestFactory()).isNotNull();
        assertThat(restTemplate.getInterceptors()).isEmpty();
    }

    @Test
    void shouldCreateRestClientThatSendsRequests() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/test", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://localhost:" + server.getAddress().getPort() + "/test";
            new ApplicationContextRunner()
                .withUserConfiguration(HttpClientRestConfiguration.class)
                .run(context -> assertThat(
                    context.getBean(RestClient.class).get().uri(url).retrieve().body(String.class)).isEqualTo("ok"));
        } finally {
            server.stop(0);
        }
    }

    // The integration tests create beans lazily, so they do not notice when this library needs a bean we lack.
    @Test
    void shouldProvideTheBeansTheDocumentManagementClientNeedsToStart() {
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                DocumentManagementClientAutoConfiguration.class,
                FeignAutoConfiguration.class,
                HttpMessageConvertersAutoConfiguration.class))
            .withUserConfiguration(HttpClientRestConfiguration.class)
            .withBean(ObjectMapper.class)
            .withPropertyValues("document_management.url=http://localhost")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(DocumentUploadClientApi.class));
    }
}
