package uk.gov.hmcts.reform.civil.service.docmosis;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import uk.gov.hmcts.reform.civil.client.DocmosisApiClient;
import uk.gov.hmcts.reform.civil.config.DocmosisConfiguration;
import uk.gov.hmcts.reform.civil.model.docmosis.DocmosisDocument;
import uk.gov.hmcts.reform.civil.model.docmosis.DocmosisRequest;
import uk.gov.hmcts.reform.civil.model.docmosis.sealedclaim.SealedClaimForm;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.service.docmosis.DocmosisTemplates.N1;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class DocumentGeneratorServiceTest {

    @Mock
    private DocmosisApiClient docmosisApiClient;

    @Captor
    ArgumentCaptor<DocmosisRequest> argumentCaptor;

    @InjectMocks
    private DocumentGeneratorService documentGeneratorService;

    @Mock
    private DocmosisConfiguration configuration;

    @Spy
    private ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();

    @Test
    void shouldInvokeTornado() {
        SealedClaimForm sealedClaimForm = new SealedClaimForm().setIssueDate(LocalDate.now());

        byte[] expectedResponse = {1, 2, 3};
        when(docmosisApiClient.createDocument(argumentCaptor.capture())).thenReturn(expectedResponse);

        DocmosisDocument docmosisDocument = documentGeneratorService.generateDocmosisDocument(sealedClaimForm, N1);
        assertThat(docmosisDocument.getBytes()).isEqualTo(expectedResponse);

        assertThat(argumentCaptor.getValue().getTemplateName()).isEqualTo(N1.getTemplate());
        assertThat(argumentCaptor.getValue().getOutputFormat()).isEqualTo("pdf");
    }

    @Test
    void shouldInvokeTornado_whenDocx() {
        SealedClaimForm sealedClaimForm = new SealedClaimForm().setIssueDate(LocalDate.now());

        byte[] expectedResponse = {1, 2, 3};
        when(docmosisApiClient.createDocument(argumentCaptor.capture())).thenReturn(expectedResponse);

        DocmosisDocument docmosisDocument = documentGeneratorService.generateDocmosisDocument(sealedClaimForm, N1, "docx");
        assertThat(docmosisDocument.getBytes()).isEqualTo(expectedResponse);

        assertThat(argumentCaptor.getValue().getTemplateName()).isEqualTo(N1.getTemplate());
        assertThat(argumentCaptor.getValue().getOutputFormat()).isEqualTo("docx");
    }

    @Test
    void shouldThrowWhenTornadoFails() {
        when(docmosisApiClient.createDocument(argumentCaptor.capture())).thenThrow(new HttpClientErrorException(
            HttpStatus.NOT_FOUND,
            "not found"
        ));

        Map<String, Object> placeholders = Map.of();

        HttpClientErrorException httpClientErrorException =
            assertThrows(
                HttpClientErrorException.class,
                () -> documentGeneratorService.generateDocmosisDocument(
                    placeholders,
                    N1,
                    "pdf"
                )
            );

        assertThat(httpClientErrorException).hasMessageContaining("404 not found");
    }

    @Test
    void shouldThrowWhenTornadoReturnsNullBody() {
        when(docmosisApiClient.createDocument(argumentCaptor.capture())).thenReturn(null);

        DocumentGenerationFailedException exception = assertThrows(
            DocumentGenerationFailedException.class,
            () -> documentGeneratorService.generateDocmosisDocument(Map.of(), N1, "pdf")
        );

        assertThat(exception)
            .hasMessageContaining("Docmosis document generation returned an empty response")
            .hasMessageContaining(N1.getTemplate());
    }

    @Test
    void shouldThrowWhenTornadoReturnsEmptyBody() {
        when(docmosisApiClient.createDocument(argumentCaptor.capture())).thenReturn(new byte[0]);

        DocumentGenerationFailedException exception = assertThrows(
            DocumentGenerationFailedException.class,
            () -> documentGeneratorService.generateDocmosisDocument(Map.of(), N1, "pdf")
        );

        assertThat(exception)
            .hasMessageContaining("Docmosis document generation returned an empty response")
            .hasMessageContaining(N1.getTemplate());
    }
}
