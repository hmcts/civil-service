package uk.gov.hmcts.reform.civil.handler.callback.camunda.docmosis;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import uk.gov.hmcts.reform.civil.config.NonEmptyJacksonInclusionConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.docmosis.aos.AcknowledgementOfClaimGeneratorForSpec;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.GENERATE_ACKNOWLEDGEMENT_OF_CLAIM_SPEC;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.ACKNOWLEDGEMENT_OF_CLAIM;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.SEALED_CLAIM;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.wrapElements;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = {
    GenerateAcknowledgementOfClaimForSpecCallbackHandler.class,
    JacksonAutoConfiguration.class,
    NonEmptyJacksonInclusionConfiguration.class
})
class GenerateAcknowledgementOfClaimForSpecHandlerTest extends BaseCallbackHandlerTest {

    public static final CaseDocument DOCUMENT;

    static {
        Document documentLink = new Document();
        documentLink.setDocumentUrl("fake-url");
        documentLink.setDocumentFileName("file-name");
        documentLink.setDocumentBinaryUrl("binary-url");

        CaseDocument document = new CaseDocument();
        document.setCreatedBy("John");
        document.setDocumentName("document name");
        document.setDocumentSize(0L);
        document.setDocumentType(ACKNOWLEDGEMENT_OF_CLAIM);
        document.setCreatedDatetime(LocalDateTime.now());
        document.setDocumentLink(documentLink);
        DOCUMENT = document;
    }

    @Autowired
    private GenerateAcknowledgementOfClaimForSpecCallbackHandler handler;

    @MockitoBean
    private AcknowledgementOfClaimGeneratorForSpec acknowledgementOfClaimGenerator;
    @Autowired
    private final ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();

    @Test
    void shouldReturnCorrectActivityId_whenRequested() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().atStatePaymentSuccessful().build();

        // When
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        // Then
        assertThat(handler.camundaActivityId(params)).isEqualTo("AcknowledgeClaimGenerateAcknowledgementOfClaimForSpec");
    }

    @Test
    void shouldAddDocumentToSystemGeneratedDocuments_whenInvoked() {
        CaseDocument caseDocument = new CaseDocument();
        caseDocument.setDocumentType(SEALED_CLAIM);
        CaseData caseData = CaseDataBuilder.builder().atStatePaymentSuccessful()
            .systemGeneratedCaseDocuments(wrapElements(caseDocument))
            .build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        when(acknowledgementOfClaimGenerator.generate(any(CaseData.class), anyString())).thenReturn(DOCUMENT);
        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        verify(acknowledgementOfClaimGenerator).generate(caseData, "BEARER_TOKEN");

        CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);

        assertThat(updatedData.getSystemGeneratedCaseDocuments()).hasSize(2);
        assertThat(updatedData.getSystemGeneratedCaseDocuments().get(1).getValue()).isEqualTo(DOCUMENT);
    }

    @Test
    void testHandledEvents() {
        assertThat(handler.handledEvents()).contains(GENERATE_ACKNOWLEDGEMENT_OF_CLAIM_SPEC);
    }
}
