package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CallbackParamsBuilder;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.GenAppStateHelperService;
import uk.gov.hmcts.reform.dashboard.services.TaskListService;
import uk.gov.hmcts.reform.dashboard.services.DashboardNotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.PARENT_CLAIM_SETTLED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_SETTLED;

@ExtendWith(MockitoExtension.class)
class SettleClaimCallbackHandlerTest extends BaseCallbackHandlerTest {

    @InjectMocks
    private SettleClaimCallbackHandler handler;

    @Mock
    private TaskListService taskListService;

    @Mock
    private ObjectMapper objectMapper;

    @Mock
    private DashboardNotificationService dashboardNotificationService;

    @Mock
    private FeatureToggleService featureToggleService;

    @Mock
    private GenAppStateHelperService genAppStateHelperService;

    @Nested
    class AboutToSubmitCallback {

        @Test
        void should_go_to_claim_settled_state() {
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            CallbackParams params = CallbackParamsBuilder.builder().of(ABOUT_TO_SUBMIT, caseData).build();
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getState()).isNotNull();
            assertThat(response.getState()).isEqualTo(CASE_SETTLED.name());
            verify(genAppStateHelperService).triggerEvent(caseData, PARENT_CLAIM_SETTLED);
        }

        @Test
        void should_go_to_claim_settled_stateForLipvLr() {
            CaseData caseData = CaseDataBuilder.builder().specClaim1v1LipvLr().build();
            CallbackParams params = CallbackParamsBuilder.builder().of(ABOUT_TO_SUBMIT, caseData).build();
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getState()).isNotNull();
            assertThat(response.getState()).isEqualTo(CASE_SETTLED.name());
        }

        @Test
        void should_go_to_claim_settled_stateForLrvLip() {
            CaseData caseData = CaseDataBuilder.builder().specClaim1v1LrVsLip().build();
            CallbackParams params = CallbackParamsBuilder.builder().of(ABOUT_TO_SUBMIT, caseData).build();
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);
            assertThat(response.getState()).isNotNull();
            assertThat(response.getState()).isEqualTo(CASE_SETTLED.name());
        }
    }

    @Nested
    class SubmittedCallback {

        @Test
        void should_include_header_and_body() {
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            CallbackParams params = CallbackParamsBuilder.builder().of(SUBMITTED, caseData).build();
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler
                .handle(params);
            Assertions.assertTrue(response.getConfirmationHeader().contains("# Claim marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }

        @Test
        void should_disable_task_list_items() {
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            caseData.setCcdCaseReference(1234L);
            caseData.setApplicant1Represented(YesOrNo.NO);
            caseData.setRespondent1Represented(YesOrNo.NO);

            CallbackParams params = CallbackParamsBuilder.builder().of(SUBMITTED, caseData).build();
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler
                .handle(params);
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "CLAIMANT",
                "Application.View"
            );
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "DEFENDANT",
                "Application.View"
            );
            Assertions.assertTrue(response.getConfirmationHeader().contains("# Claim marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }

        @Test
        void should_not_disable_task_list_items_when_qmlr_is_on_and_eacourt() {
            when(featureToggleService.isLocationWhiteListed(any())).thenReturn(true);
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            caseData.setCcdCaseReference(1234L);
            caseData.setApplicant1Represented(YesOrNo.NO);
            caseData.setRespondent1Represented(YesOrNo.NO);

            CallbackParams params = CallbackParamsBuilder.builder().of(SUBMITTED, caseData).build();
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler
                .handle(params);
            verify(taskListService, times(0)).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "CLAIMANT",
                "Application.View"
            );
            verify(taskListService, times(0)).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "DEFENDANT",
                "Application.View"
            );
            Assertions.assertTrue(response.getConfirmationHeader().contains("# Claim marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }

        @Test
        void should_disable_task_list_items_when_qmlr_is_on_and_non_eaCourt() {
            when(featureToggleService.isLocationWhiteListed(any())).thenReturn(false);
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            caseData.setCcdCaseReference(1234L);
            caseData.setApplicant1Represented(YesOrNo.NO);
            caseData.setRespondent1Represented(YesOrNo.NO);

            CallbackParams params = CallbackParamsBuilder.builder().of(SUBMITTED, caseData).build();
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler
                .handle(params);
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "CLAIMANT",
                "Application.View"
            );
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "DEFENDANT",
                "Application.View"
            );
            Assertions.assertTrue(response.getConfirmationHeader().contains("# Claim marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }

        @Test
        void should_disable_task_list_items_when_qmlr_is_on_and_location_null() {
            when(featureToggleService.isLocationWhiteListed(null)).thenReturn(false);
            CaseData caseData = CaseDataBuilder.builder().buildJudmentOnlineCaseDataWithPaymentByInstalment();
            caseData.setCaseManagementLocation(null);
            caseData.setCcdCaseReference(1234L);
            caseData.setApplicant1Represented(YesOrNo.NO);
            caseData.setRespondent1Represented(YesOrNo.NO);

            CallbackParams params = CallbackParamsBuilder.builder().of(SUBMITTED, caseData).build();
            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler
                .handle(params);
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "CLAIMANT",
                "Application.View"
            );
            verify(taskListService).makeProgressAbleTasksInactiveForCaseIdentifierAndRoleExcludingTemplate(
                caseData.getCcdCaseReference().toString(),
                "DEFENDANT",
                "Application.View"
            );
            Assertions.assertTrue(response.getConfirmationHeader().contains("# Claim marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }
    }
}
