package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.CANCEL_UNISSUED_CLAIM;

@ExtendWith(MockitoExtension.class)
class CancelUnissuedClaimCallbackHandlerTest extends BaseCallbackHandlerTest {

    private CancelUnissuedClaimCallbackHandler handler;
    private ObjectMapper objectMapper;

    @Mock
    private FeatureToggleService featureToggleService;

    @BeforeEach
    void setup() {
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        lenient().when(featureToggleService.isEarlyClaimTerminationEnabled()).thenReturn(true);
        handler = new CancelUnissuedClaimCallbackHandler(objectMapper, featureToggleService);
    }

    private CaseData eligibleCaseData() {
        CaseData caseData = CaseDataBuilder.builder().atStateClaimSubmitted().build();
        caseData.setCaseAccessCategory(CaseCategory.SPEC_CLAIM);
        caseData.setApplicant1Represented(YesOrNo.NO);
        caseData.setCcdState(CaseState.PENDING_CASE_ISSUED);
        return caseData;
    }

    private CaseData eligibleLrCaseData(CaseCategory caseCategory) {
        CaseData caseData = CaseDataBuilder.builder().atStateClaimSubmitted().build();
        caseData.setCaseAccessCategory(caseCategory);
        caseData.setApplicant1Represented(YesOrNo.YES);
        caseData.setCcdState(CaseState.PENDING_CASE_ISSUED);
        return caseData;
    }

    @Nested
    class AboutToStartCallback {

        @Test
        void shouldReturnNoError_whenSpecLipClaimantOneVOnePendingCaseIssued() {
            CallbackParams params = callbackParamsOf(eligibleCaseData(), ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldReturnError_whenEarlyClaimTerminationFlagIsOff() {
            when(featureToggleService.isEarlyClaimTerminationEnabled()).thenReturn(false);
            CallbackParams params = callbackParamsOf(eligibleCaseData(), ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenUnspecClaim() {
            CaseData caseData = eligibleCaseData();
            caseData.setCaseAccessCategory(CaseCategory.UNSPEC_CLAIM);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnNoError_whenSpecLrClaimantOneVOnePendingCaseIssued() {
            CallbackParams params = callbackParamsOf(eligibleLrCaseData(CaseCategory.SPEC_CLAIM), ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldReturnNoError_whenUnspecLrClaimantOneVOnePendingCaseIssued() {
            CallbackParams params = callbackParamsOf(eligibleLrCaseData(CaseCategory.UNSPEC_CLAIM), ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }

        @Test
        void shouldReturnError_whenLrClaimantMultiParty() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimSubmitted()
                .multiPartyClaimTwoDefendantSolicitors().build();
            caseData.setCaseAccessCategory(CaseCategory.UNSPEC_CLAIM);
            caseData.setApplicant1Represented(YesOrNo.YES);
            caseData.setCcdState(CaseState.PENDING_CASE_ISSUED);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenLrClaimAlreadyIssued() {
            CaseData caseData = eligibleLrCaseData(CaseCategory.UNSPEC_CLAIM);
            caseData.setCcdState(CaseState.CASE_ISSUED);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenMultiParty() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimSubmitted()
                .multiPartyClaimTwoDefendantSolicitors().build();
            caseData.setCaseAccessCategory(CaseCategory.SPEC_CLAIM);
            caseData.setApplicant1Represented(YesOrNo.NO);
            caseData.setCcdState(CaseState.PENDING_CASE_ISSUED);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenClaimAlreadyIssued() {
            CaseData caseData = eligibleCaseData();
            caseData.setCcdState(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenLipClaimFeePaidAndPendingCaseIssued() {
            CaseData caseData = eligibleCaseData();
            caseData.setIssueDate(LocalDate.now());
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnError_whenLrClaimFeePaidAndPendingCaseIssued() {
            CaseData caseData = eligibleLrCaseData(CaseCategory.SPEC_CLAIM);
            caseData.setIssueDate(LocalDate.now());
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @ParameterizedTest
        @EnumSource(value = BusinessProcessStatus.class, names = {"READY", "DISPATCHED", "STARTED"})
        void shouldReturnError_whenAnotherBusinessProcessInProgress(BusinessProcessStatus status) {
            CaseData caseData = eligibleCaseData();
            caseData.setBusinessProcess(new BusinessProcess().setStatus(status).setCamundaEvent("CITIZEN_CLAIM_ISSUE_PAYMENT"));
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).containsExactly(CancelUnissuedClaimCallbackHandler.EVENT_NOT_ALLOWED);
        }

        @Test
        void shouldReturnNoError_whenPreviousBusinessProcessFinished() {
            CaseData caseData = eligibleLrCaseData(CaseCategory.UNSPEC_CLAIM);
            caseData.setBusinessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.FINISHED).setCamundaEvent("CREATE_CLAIM"));
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getErrors()).isEmpty();
        }
    }

    @Nested
    class MidEventPopulateBlankReason {

        private static final String PAGE_ID = "populate-cancel-reason";

        private AboutToStartOrSubmitCallbackResponse validate(String reason) {
            CaseData caseData = eligibleLrCaseData(CaseCategory.UNSPEC_CLAIM);
            caseData.setCancelUnissuedClaimReason(reason);
            CallbackParams params = callbackParamsOf(caseData, MID, PAGE_ID);
            return (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        }

        @Test
        void shouldReturnSpacePlaceholder_whenReasonNotProvided() {
            var response = validate(null);

            assertThat(response.getErrors()).isNullOrEmpty();
            assertThat(response.getData()).containsEntry("cancelUnissuedClaimReason", " ");
        }

        @Test
        void shouldReturnSpacePlaceholder_whenReasonIsBlank() {
            var response = validate("   ");

            assertThat(response.getErrors()).isNullOrEmpty();
            assertThat(response.getData()).containsEntry("cancelUnissuedClaimReason", " ");
        }

        @Test
        void shouldNotReturnData_whenReasonProvided() {
            var response = validate("Settled outside the portal");

            assertThat(response.getErrors()).isNullOrEmpty();
            assertThat(response.getData()).isNull();
        }
    }

    @Nested
    class SubmittedCallback {

        @Test
        void shouldReturnConfirmation_whenLrClaimant() {
            CallbackParams params = callbackParamsOf(eligibleLrCaseData(CaseCategory.SPEC_CLAIM), SUBMITTED);

            var response = (SubmittedCallbackResponse) handler.handle(params);

            assertThat(response.getConfirmationHeader()).isEqualTo(CancelUnissuedClaimCallbackHandler.CONFIRMATION_HEADER);
            assertThat(response.getConfirmationBody()).isEqualTo(CancelUnissuedClaimCallbackHandler.CONFIRMATION_BODY);
        }

        @Test
        void shouldReturnEmptyConfirmation_whenLipClaimant() {
            CallbackParams params = callbackParamsOf(eligibleCaseData(), SUBMITTED);

            var response = (SubmittedCallbackResponse) handler.handle(params);

            assertThat(response.getConfirmationHeader()).isNull();
            assertThat(response.getConfirmationBody()).isNull();
        }
    }

    @Nested
    class AboutToSubmitCallback {

        @Test
        void shouldSetPreviousStateCancelledDateBusinessProcessAndKeepReason() {
            CaseData caseData = eligibleCaseData();
            caseData.setCancelUnissuedClaimReason("Settled outside the portal");
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            CaseData updated = objectMapper.convertValue(response.getData(), CaseData.class);

            assertThat(updated.getPreviousCCDState()).isEqualTo(CaseState.PENDING_CASE_ISSUED);
            assertThat(updated.getCancelUnissuedClaimReason()).isEqualTo("Settled outside the portal");
            assertThat(updated.getCancelUnissuedClaimDate()).isEqualTo(LocalDate.now());
            assertThat(updated.getBusinessProcess().getCamundaEvent()).isEqualTo(CANCEL_UNISSUED_CLAIM.name());
            assertThat(updated.getBusinessProcess().getStatus()).isEqualTo(BusinessProcessStatus.READY);
        }
    }

    @Nested
    class AboutToSubmitReasonCleanup {

        private CaseData submit(CaseData caseData) {
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            return objectMapper.convertValue(response.getData(), CaseData.class);
        }

        @Test
        void shouldClearSpacePlaceholder_whenLrClaimant() {
            CaseData caseData = eligibleLrCaseData(CaseCategory.UNSPEC_CLAIM);
            caseData.setCancelUnissuedClaimReason(" ");

            assertThat(submit(caseData).getCancelUnissuedClaimReason()).isNull();
        }

        @Test
        void shouldStripReason_whenLrClaimant() {
            CaseData caseData = eligibleLrCaseData(CaseCategory.SPEC_CLAIM);
            caseData.setCancelUnissuedClaimReason(" Settled outside the portal ");

            assertThat(submit(caseData).getCancelUnissuedClaimReason()).isEqualTo("Settled outside the portal");
        }

        @Test
        void shouldKeepReasonUnchanged_whenLipClaimant() {
            CaseData caseData = eligibleCaseData();
            caseData.setCancelUnissuedClaimReason(" Settled outside the portal ");

            assertThat(submit(caseData).getCancelUnissuedClaimReason()).isEqualTo(" Settled outside the portal ");
        }
    }

    @Test
    void handledEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).containsOnly(CANCEL_UNISSUED_CLAIM);
    }
}
