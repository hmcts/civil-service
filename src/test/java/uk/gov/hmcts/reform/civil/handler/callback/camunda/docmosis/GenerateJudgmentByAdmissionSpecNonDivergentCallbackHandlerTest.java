package uk.gov.hmcts.reform.civil.handler.callback.camunda.docmosis;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.citizenui.CaseDataLiP;
import uk.gov.hmcts.reform.civil.model.citizenui.ChooseHowToProceed;
import uk.gov.hmcts.reform.civil.model.citizenui.ClaimantLiPResponse;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.SystemGeneratedDocumentService;
import uk.gov.hmcts.reform.civil.service.docmosis.claimantresponse.RequestJudgmentByAdmissionOrDeterminationResponseDocGenerator;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.DEFENDANT_DEFENCE;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class GenerateJudgmentByAdmissionSpecNonDivergentCallbackHandlerTest extends BaseCallbackHandlerTest {

    @Mock
    private final ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();

    @InjectMocks
    private GenerateJudgmentByAdmissionSpecNonDivergentCallbackHandler handler;

    @Mock
    private RequestJudgmentByAdmissionOrDeterminationResponseDocGenerator formGenerator;

    @Mock
    private SystemGeneratedDocumentService systemGeneratedDocumentService;

    private static final List<CaseDocument> listForm = new ArrayList<>();
    private static final String BEARER_TOKEN = "BEARER_TOKEN";

    @BeforeEach
    void addDocs() {
        Document documentLink = new Document();
        documentLink.setDocumentUrl("fake-url");
        documentLink.setDocumentFileName("file-name");
        documentLink.setDocumentBinaryUrl("binary-url");

        CaseDocument document1 = new CaseDocument();
        document1.setCreatedBy("John");
        document1.setDocumentName("document name");
        document1.setDocumentSize(0L);
        document1.setDocumentType(DEFENDANT_DEFENCE);
        document1.setCreatedDatetime(LocalDateTime.now());
        document1.setDocumentLink(documentLink);
        listForm.add(document1);
    }

    @Test
    void shouldGenerateClaimantForm() {
        given(formGenerator.generateNonDivergentDocs(any(CaseData.class), anyString(), any(CaseEvent.class))).willReturn(listForm);
        CaseData caseData = CaseDataBuilder.builder().build();
        ClaimantLiPResponse claimantLiPResponse = new ClaimantLiPResponse();
        claimantLiPResponse.setApplicant1ChoosesHowToProceed(ChooseHowToProceed.REQUEST_A_CCJ);
        CaseDataLiP caseDataLiP  = new CaseDataLiP();
        caseDataLiP.setApplicant1LiPResponse(claimantLiPResponse);
        caseData.setCaseDataLiP(caseDataLiP);

        CaseEvent event = CaseEvent.GEN_JUDGMENT_BY_ADMISSION_DOC_CLAIMANT;
        handler.handle(callbackParamsOf(caseData, event, ABOUT_TO_SUBMIT));
        verify(formGenerator).generateNonDivergentDocs(caseData, BEARER_TOKEN, event);
    }

    @Test
    void shouldGenerateDefendantForm() {
        given(formGenerator.generateNonDivergentDocs(any(CaseData.class), anyString(), any(CaseEvent.class))).willReturn(listForm);
        CaseData caseData = CaseDataBuilder.builder().build();
        ClaimantLiPResponse claimantLiPResponse = new ClaimantLiPResponse();
        claimantLiPResponse.setApplicant1ChoosesHowToProceed(ChooseHowToProceed.REQUEST_A_CCJ);
        CaseDataLiP caseDataLiP  = new CaseDataLiP();
        caseDataLiP.setApplicant1LiPResponse(claimantLiPResponse);
        caseData.setCaseDataLiP(caseDataLiP);

        CaseEvent event = CaseEvent.GEN_JUDGMENT_BY_ADMISSION_DOC_DEFENDANT;
        handler.handle(callbackParamsOf(caseData, event, ABOUT_TO_SUBMIT));
        verify(formGenerator).generateNonDivergentDocs(caseData, BEARER_TOKEN, event);
    }
}
