package uk.gov.hmcts.reform.civil.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import uk.gov.hmcts.reform.document.DocumentManagementClientAutoConfiguration;
import uk.gov.hmcts.reform.document.DocumentUploadClientApi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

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
    void shouldCreateRestClientThatSharesTheRestTemplateRequestFactory() {
        HttpClientRestConfiguration configuration = new HttpClientRestConfiguration();
        RestTemplate restTemplate = configuration.restTemplate();
        MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
        server.expect(requestTo("http://localhost/test"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess("ok", MediaType.TEXT_PLAIN));

        RestClient restClient = configuration.restClient(restTemplate);

        assertThat(restClient.get().uri("http://localhost/test").retrieve().body(String.class)).isEqualTo("ok");
        server.verify();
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
