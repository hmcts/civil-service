package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.Document;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.enums.DecisionOnRequestReconsiderationOptions;
import uk.gov.hmcts.reform.civil.enums.ReconsiderationParties;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.enums.dq.Language;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.UpholdingPreviousOrderReason;
import uk.gov.hmcts.reform.civil.model.citizenui.CaseDataLiP;
import uk.gov.hmcts.reform.civil.model.citizenui.RespondentLiPResponse;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.sdo.ReasonForReconsideration;
import uk.gov.hmcts.reform.civil.model.sdo.ResponseToReconsideration;
import uk.gov.hmcts.reform.civil.model.welshenhancements.PreTranslationDocumentType;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.docmosis.sdo.RequestReconsiderationGeneratorService;
import uk.gov.hmcts.reform.civil.utils.AssignCategoryId;
import uk.gov.hmcts.reform.civil.utils.ElementUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.DECISION_ON_RECONSIDERATION_REQUEST;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.DECISION_MADE_ON_APPLICATIONS;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.DATE;
import static uk.gov.hmcts.reform.civil.helpers.DateFormatHelper.formatLocalDateTime;

@ExtendWith(MockitoExtension.class)
class JudgeDecisionOnReconsiderationRequestCallbackHandlerTest extends BaseCallbackHandlerTest {

    private JudgeDecisionOnReconsiderationRequestCallbackHandler handler;

    private ObjectMapper mapper;

    @Mock
    private RequestReconsiderationGeneratorService requestReconsiderationGeneratorService;

    @Mock
    private FeatureToggleService featureToggleService;

    private static final String CONFIRMATION_HEADER = "# Response has been submitted";
    private static final String CONFIRMATION_BODY_YES = "### Upholding previous order \n" +
        "A notification will be sent to the party applying for the request for reconsideration.";
    private static final String CONFIRMATION_BODY_CREATE_SDO = "### Amend previous order and create new SDO \n" +
        "A new SDO task has been created for this case and appears in 'Available tasks' on your dashboard. You will " +
        "need to go there to reselect the case to continue.";
    private static final String CONFIRMATION_BODY_CREATE_GENERAL_ORDER = "### Amend previous order and create a " +
        "general order" +
        " \n" +
        "To make a bespoke order in this claim, select 'General order' from the dropdown menu on the right of the " +
        "screen on your dashboard.";
    private static final String CONFIRMATION_BODY_CREATE_MAKE_AN_ORDER = "### Amend previous order and create a " +
        "general order" +
        " \n" +
        "To make a bespoke order in this claim, select 'Make an order' from the dropdown menu on the right of the " +
        "screen on your dashboard.";
    private static final String UPHOLDING_PREVIOUS_ORDER_REASON = "Having read the application for reconsideration of " +
        "the Legal Advisor's order dated %s and the court file \n 1.The application for reconsideration of the order " +
        "is dismissed.";

    private List<Element<CaseDocument>> sdoDocList;

    private static final CaseDocument document;

    static {
        Document documentLink = new Document()
            .setDocumentUrl("fake-url")
            .setDocumentFileName("file-name")
            .setDocumentBinaryUrl("binary-url");
        CaseDocument doc = new CaseDocument()
            .setCreatedBy("John")
            .setDocumentName("document name")
            .setDocumentSize(0L)
            .setDocumentType(DECISION_MADE_ON_APPLICATIONS)
            .setCreatedDatetime(LocalDateTime.now())
            .setDocumentLink(documentLink);
        document = doc;
    }

    @Test
    void handleEventsReturnsTheExpectedCallbackEvents() {
        assertThat(handler.handledEvents()).containsOnly(DECISION_ON_RECONSIDERATION_REQUEST);
    }

    @BeforeEach
    void setUp() {
        mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        AssignCategoryId assignCategoryId = new AssignCategoryId();
        handler = new JudgeDecisionOnReconsiderationRequestCallbackHandler(mapper, requestReconsiderationGeneratorService,
                                                                           assignCategoryId, featureToggleService
        );
        sdoDocList = new ArrayList<>();
        Document docLink1 = new Document();
        docLink1.setDocumentUrl("test");
        CaseDocument sdoDoc = new CaseDocument();
        sdoDoc.setDocumentType(DocumentType.SDO_ORDER);
        sdoDoc.setDocumentLink(docLink1);
        sdoDoc.setCreatedDatetime(LocalDateTime.now().minusDays(10));

        Document docLink2 = new Document();
        docLink2.setDocumentUrl("test");
        CaseDocument sdoDoc2 = new CaseDocument();
        sdoDoc2.setDocumentType(DocumentType.SDO_ORDER);
        sdoDoc2.setDocumentLink(docLink2);
        sdoDoc2.setCreatedDatetime(LocalDateTime.now());

        sdoDocList.add(ElementUtils.element(sdoDoc));
        sdoDocList.add(ElementUtils.element(sdoDoc2));
    }

    @Nested
    class AboutToStartCallback {
        @Test
        void shouldHydrateSingleLegacyApplicantReasonAsRequest() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs")
                ).build();
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs"));
            assertThat(updatedCaseData.getReconsiderationResponse()).isNull();
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isEqualTo(YesOrNo.YES);
        }

        @Test
        void shouldHydrateBothLegacyReasonsUsingDocumentTimestamps() {
            CaseDocument applicantDocument = new CaseDocument().setCreatedDatetime(LocalDateTime.now().minusDays(3));
            CaseDocument respondentDocument = new CaseDocument().setCreatedDatetime(LocalDateTime.now().minusDays(2));
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs")
                )
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Defendant comments", "Defendant - John Smith")
                ).build();
            caseData.setRequestForReconsiderationDocument(applicantDocument);
            caseData.setRequestForReconsiderationDocumentRes(respondentDocument);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs"));
            assertThat(updatedCaseData.getReconsiderationResponse())
                .isEqualTo(new ResponseToReconsideration("Defendant - John Smith", "Defendant comments"));
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
        }

        @Test
        void shouldHydrateBothLegacyReasonsUsingLatestSubmitterWhenDocumentsAreUnavailable() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Claimant comments", "Claimant - Joe Blogs")
                )
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Defendant reasons", "Defendant - John Smith")
                ).build();
            caseData.setCasePartyRequestForReconsideration("Respondent1");
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Claimant comments", "Claimant - Joe Blogs"));
            assertThat(updatedCaseData.getReconsiderationResponse())
                .isEqualTo(new ResponseToReconsideration("Defendant - John Smith", "Defendant reasons"));
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
        }

        @Test
        void shouldHydrateLRvLRPreReleaseCaseWhenBothDocumentsAreUnavailableAndRespondent1IsLatestSubmitter() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Applicant reasons", "Applicant Solicitor - Claimant Firm")
                )
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Respondent comments", "Respondent Solicitor - Defendant Firm")
                ).build();
            caseData.setCasePartyRequestForReconsideration("Respondent1");
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Applicant reasons", "Applicant Solicitor - Claimant Firm"));
            assertThat(updatedCaseData.getReconsiderationResponse())
                .isEqualTo(new ResponseToReconsideration("Respondent Solicitor - Defendant Firm", "Respondent comments"));
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isEqualTo(YesOrNo.YES);
        }

        @Test
        void shouldLeaveLegacyReasonsUnconvertedWhenSubmissionOrderIsUnknown() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs")
                )
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Defendant comments", "Defendant - John Smith")
                ).build();
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest()).isNull();
            assertThat(updatedCaseData.getReconsiderationResponse()).isNull();
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isNull();
        }

        @Test
        void shouldNotChangeAlreadyConvertedReasons() {
            ReasonForReconsideration existingRequest = new ReasonForReconsideration("Request", "Claimant - Joe Blogs");
            ResponseToReconsideration existingResponse = new ResponseToReconsideration("Defendant - John Smith", "Comments");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Legacy reasons", "Defendant - John Smith")
                ).build();
            caseData.setReconsiderationRequest(existingRequest);
            caseData.setReconsiderationResponse(existingResponse);
            caseData.setReconsiderationRequestingParty(ReconsiderationParties.APPLICANT);
            caseData.setIsReconsiderationRoleAgnostic(YesOrNo.YES);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest()).isEqualTo(existingRequest);
            assertThat(updatedCaseData.getReconsiderationResponse()).isEqualTo(existingResponse);
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
        }

        @Test
        void shouldNotHydrateMultiPartyReasons() {
            Party respondent2 = new Party().setIndividualFirstName("Second").setIndividualLastName("John Smith")
                .setType(Party.Type.INDIVIDUAL);
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList)
                .addRespondent2(YesOrNo.YES).respondent2(respondent2)
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Claimant reasons", "Claimant - Joe Blogs")
                ).build();
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_START)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest()).isNull();
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isNull();
        }

        @Test
        void shouldPopulateUpholdingPreviousOrderReason() {
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            String reason = String.format(UPHOLDING_PREVIOUS_ORDER_REASON, formatLocalDateTime(LocalDateTime.now(), DATE));
            //Then: upholding reason should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo(reason);
        }

        @Test
        void shouldPopulateUpholdingPreviousOrderReasonWithWelshFlagEnabledWithClaimant() {
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().claimantBilingualLanguagePreference("BOTH").atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            String reason = String.format(UPHOLDING_PREVIOUS_ORDER_REASON, formatLocalDateTime(LocalDateTime.now(), DATE));
            //Then: upholding reason should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo(reason);
            assertThat(response.getData()).extracting("bilingualHint").isEqualTo("Yes");
        }

        @Test
        void shouldPopulateUpholdingPreviousOrderReasonWithWelshFlagEnabledWithRespondentLang() {
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().claimantBilingualLanguagePreference("ENGLISH")
                .atStateClaimDetailsNotified()
                .build();
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage("BOTH");
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setSystemGeneratedCaseDocuments(sdoDocList);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            String reason = String.format(UPHOLDING_PREVIOUS_ORDER_REASON, formatLocalDateTime(LocalDateTime.now(), DATE));
            //Then: upholding reason should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo(reason);
            assertThat(response.getData()).extracting("bilingualHint").isEqualTo("Yes");
        }

        @Test
        void shouldPopulateUpholdingPreviousOrderReasonWithWelshFlagEnabledWithRespondentLangAndClaimant() {
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().claimantBilingualLanguagePreference("BOTH")
                .atStateClaimDetailsNotified()
                .build();
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage("BOTH");
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setSystemGeneratedCaseDocuments(sdoDocList);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            String reason = String.format(UPHOLDING_PREVIOUS_ORDER_REASON, formatLocalDateTime(LocalDateTime.now(), DATE));
            //Then: upholding reason should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo(reason);
            assertThat(response.getData()).extracting("bilingualHint").isEqualTo("Yes");
        }

        @Test
        void shouldPopulateUpholdingPreviousOrderReasonWithWelshFlagEnabledWithNoRespondentLangAndClaimant() {
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().claimantBilingualLanguagePreference("ENGLISH")
                .atStateClaimDetailsNotified()
                .build();
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage("ENGLISH");
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setSystemGeneratedCaseDocuments(sdoDocList);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            String reason = String.format(UPHOLDING_PREVIOUS_ORDER_REASON, formatLocalDateTime(LocalDateTime.now(), DATE));
            //Then: upholding reason should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo(reason);
            assertThat(response.getData()).extracting("bilingualHint").isNull();
        }
    }

    @Nested
    class MidCallback {
        @Test
        void shouldPopulateDecisionOnReconsiderationDoc() {
            //Given : Casedata
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(
                    DecisionOnRequestReconsiderationOptions.YES);
            String pageId = "generate-judge-decision-order";
            CallbackParams params = callbackParamsOf(caseData, MID, pageId);

            when(requestReconsiderationGeneratorService.generate(any(CaseData.class), anyString())).thenReturn(document);
            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getDecisionOnReconsiderationDocument()).isNotNull();
        }
    }

    @Nested
    class AboutToSubmitCallback {
        @Test
        void shouldPersistHydratedLegacyReasonWhenJudgeSubmitsDecision() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(new ArrayList<>())
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Defendant reasons", "Defendant - Defendant")
                ).build();
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.CREATE_SDO);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_SUBMIT)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Defendant reasons", "Defendant - Defendant"));
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.RESPONDENT1);
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isEqualTo(YesOrNo.YES);
        }

        @Test
        void shouldPersistHydratedLRvLRPreReleaseCaseWhenJudgeSubmitsDecision() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(new ArrayList<>())
                .reasonForReconsiderationApplicant(
                    new ReasonForReconsideration("Applicant reasons", "Applicant Solicitor - Claimant Firm")
                )
                .reasonForReconsiderationRespondent1(
                    new ReasonForReconsideration("Respondent comments", "Respondent Solicitor - Defendant Firm")
                ).build();
            caseData.setCasePartyRequestForReconsideration("Respondent1");
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.CREATE_SDO);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(
                callbackParamsOf(caseData, ABOUT_TO_SUBMIT)
            );

            CaseData updatedCaseData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedCaseData.getReconsiderationRequest())
                .isEqualTo(new ReasonForReconsideration("Applicant reasons", "Applicant Solicitor - Claimant Firm"));
            assertThat(updatedCaseData.getReconsiderationResponse())
                .isEqualTo(new ResponseToReconsideration("Respondent Solicitor - Defendant Firm", "Respondent comments"));
            assertThat(updatedCaseData.getReconsiderationRequestingParty()).isEqualTo(ReconsiderationParties.APPLICANT);
            assertThat(updatedCaseData.getIsReconsiderationRoleAgnostic()).isEqualTo(YesOrNo.YES);
        }

        @Test
        void shouldPopulateDecisionOnReconsiderationDetails() {
            //Given : Casedata
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(
                    DecisionOnRequestReconsiderationOptions.YES);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: setAsideDate should be set correctly
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo("Reason1");
            assertThat(response.getData()).extracting("decisionOnRequestReconsiderationOptions")
                .isEqualTo(DecisionOnRequestReconsiderationOptions.YES.name());
        }

        @Test
        void shouldGenerateDocAndCallBusinessProcessIfDecisionUpheld() {
            //Given : Casedata
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(new ArrayList<>()).build();
            caseData.setDecisionOnReconsiderationDocument(document);
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.YES);
            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(false);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo("Reason1");
            assertThat(response.getData()).extracting("decisionOnRequestReconsiderationOptions")
                .isEqualTo(DecisionOnRequestReconsiderationOptions.YES.name());
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments().size()).isOne();
            assertThat(updatedData.getDecisionOnReconsiderationDocument()).isNull();
            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent", "status")
                .containsOnly(DECISION_ON_RECONSIDERATION_REQUEST.name(), "READY");
        }

        @ParameterizedTest
        @CsvSource({"ENGLISH, ENGLISH, ENGLISH, ENGLISH"})
        void shouldGenerateDocAndCallBusinessProcessIfDecisionUpheldWhenWelshlanguageNotSelected(String claimantLang, String respondentLang,
            Language claimantDocLang, Language respondentDocLang) {

            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .build();
            caseData.setSystemGeneratedCaseDocuments(new ArrayList<>());
            caseData.setDecisionOnReconsiderationDocument(document);
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage(respondentLang);
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setClaimantBilingualLanguagePreference(claimantLang);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.YES);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo("Reason1");
            assertThat(response.getData()).extracting("decisionOnRequestReconsiderationOptions")
                .isEqualTo(DecisionOnRequestReconsiderationOptions.YES.name());
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments().size()).isOne();
            assertThat(updatedData.getDecisionOnReconsiderationDocument()).isNull();
            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent", "status")
                .containsOnly(DECISION_ON_RECONSIDERATION_REQUEST.name(), "READY");
        }

        @ParameterizedTest
        @CsvSource({"WELSH, ENGLISH, ENGLISH, ENGLISH"})
        void shouldGenerateDocAndCallBusinessProcessIfDecisionUpheldWhenWelshlanguageSelectedClaimantLang(String claimantLang, String respondentLang,
                                                                                                 Language claimantDocLang, Language respondentDocLang) {

            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .build();
            caseData.setSystemGeneratedCaseDocuments(new ArrayList<>());
            caseData.setDecisionOnReconsiderationDocument(document);
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage(respondentLang);
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setClaimantBilingualLanguagePreference(claimantLang);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.YES);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo("Reason1");
            assertThat(response.getData()).extracting("decisionOnRequestReconsiderationOptions")
                .isEqualTo(DecisionOnRequestReconsiderationOptions.YES.name());
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments().size()).isZero();
            assertThat(updatedData.getDecisionOnReconsiderationDocument()).isNull();
            assertThat(updatedData.getPreTranslationDocumentType()).isEqualTo(PreTranslationDocumentType.DECISION_MADE_ON_APPLICATIONS);
            assertThat(response.getData())
                .extracting("businessProcess").isNull();
        }

        @ParameterizedTest
        @CsvSource({"ENGLISH, WELSH, ENGLISH, ENGLISH"})
        void shouldGenerateDocAndCallBusinessProcessIfDecisionUpheldWhenWelshlanguageSelectedRespondentLang(String claimantLang, String respondentLang,
                                                                                                          Language claimantDocLang, Language respondentDocLang) {

            when(featureToggleService.isWelshEnabledForMainCase()).thenReturn(true);
            //Given : Casedata
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .build();
            caseData.setSystemGeneratedCaseDocuments(new ArrayList<>());
            caseData.setDecisionOnReconsiderationDocument(document);
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            RespondentLiPResponse respondent1LiPResponse = new RespondentLiPResponse();
            respondent1LiPResponse.setRespondent1ResponseLanguage(respondentLang);
            CaseDataLiP caseDataLiP = new CaseDataLiP();
            caseDataLiP.setRespondent1LiPResponse(respondent1LiPResponse);
            caseData.setCaseDataLiP(caseDataLiP);
            caseData.setClaimantBilingualLanguagePreference(claimantLang);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.YES);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            assertThat(response.getData()).extracting("upholdingPreviousOrderReason")
                .extracting("reasonForReconsiderationTxtYes")
                .isEqualTo("Reason1");
            assertThat(response.getData()).extracting("decisionOnRequestReconsiderationOptions")
                .isEqualTo(DecisionOnRequestReconsiderationOptions.YES.name());
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments().size()).isZero();
            assertThat(updatedData.getPreTranslationDocumentType()).isEqualTo(PreTranslationDocumentType.DECISION_MADE_ON_APPLICATIONS);
            assertThat(updatedData.getDecisionOnReconsiderationDocument()).isNull();
            assertThat(response.getData())
                .extracting("businessProcess").isNull();
        }

        @Test
        void shouldCallBusinessProcessIfDecisionIsCreateGeneralOrder() {
            //Given : Casedata
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(null).build();
            caseData.setDecisionOnReconsiderationDocument(null);
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.CREATE_GENERAL_ORDER);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments()).isNull();
            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent", "status")
                .containsOnly(DECISION_ON_RECONSIDERATION_REQUEST.name(), "READY");
        }

        @Test
        void shouldCallBusinessProcessIfDecisionIsCreateSDO() {
            //Given : Casedata
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(null).build();
            caseData.setDecisionOnReconsiderationDocument(null);
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(DecisionOnRequestReconsiderationOptions.CREATE_SDO);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            //When: handler is called with ABOUT_TO_SUBMIT event
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            //Then: should generate doc and start business process
            CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getSystemGeneratedCaseDocuments()).isNull();
            assertThat(response.getData())
                .extracting("businessProcess")
                .extracting("camundaEvent", "status")
                .containsOnly(DECISION_ON_RECONSIDERATION_REQUEST.name(), "READY");
        }
    }

    @Nested
    class SubmittedCallback {
        @Test
        void whenSubmittedWithYes_thenIncludeHeader() {
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(
                    DecisionOnRequestReconsiderationOptions.YES);
            CallbackParams params = new CallbackParams()
                .caseData(caseData)
                .type(CallbackType.SUBMITTED);
            SubmittedCallbackResponse response =
                (SubmittedCallbackResponse) handler.handle(params);
            assertThat(response.getConfirmationHeader()).isEqualTo(CONFIRMATION_HEADER);
            assertThat(response.getConfirmationBody()).isEqualTo(CONFIRMATION_BODY_YES);
        }

        @Test
        void whenSubmittedWithCreateSDO_thenIncludeHeader() {
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            caseData.setUpholdingPreviousOrderReason(upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(
                    DecisionOnRequestReconsiderationOptions.CREATE_SDO);
            CallbackParams params = new CallbackParams()
                .caseData(caseData)
                .type(CallbackType.SUBMITTED);
            SubmittedCallbackResponse response =
                (SubmittedCallbackResponse) handler.handle(params);
            assertThat(response.getConfirmationHeader()).isEqualTo(CONFIRMATION_HEADER);
            assertThat(response.getConfirmationBody()).isEqualTo(CONFIRMATION_BODY_CREATE_SDO);
        }

        @Test
        void whenSubmittedWithCreateGeneralOrderCP_thenIncludeHeader() {
            UpholdingPreviousOrderReason upholdingPreviousOrderReason = new UpholdingPreviousOrderReason();
            upholdingPreviousOrderReason.setReasonForReconsiderationTxtYes("Reason1");
            CaseData caseData = CaseDataBuilder.builder().atStateClaimDetailsNotified()
                .systemGeneratedCaseDocuments(sdoDocList).build();
            caseData.setUpholdingPreviousOrderReason(
                    upholdingPreviousOrderReason);
            caseData.setDecisionOnRequestReconsiderationOptions(
                    DecisionOnRequestReconsiderationOptions.CREATE_GENERAL_ORDER);
            CallbackParams params = new CallbackParams()
                .caseData(caseData)
                .type(CallbackType.SUBMITTED);
            SubmittedCallbackResponse response =
                (SubmittedCallbackResponse) handler.handle(params);
            assertThat(response.getConfirmationHeader()).isEqualTo(CONFIRMATION_HEADER);
            assertThat(response.getConfirmationBody()).isEqualTo(CONFIRMATION_BODY_CREATE_MAKE_AN_ORDER);
        }
    }

}
