package uk.gov.hmcts.reform.civil.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.SubmittedCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_START;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.SUBMITTED;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UNSPEC_CLAIM_SETTLED_NOTIFICATION;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.SETTLE_CLAIM_UNSPEC;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_SETTLED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_STAYED;

@ExtendWith(MockitoExtension.class)
class SettleUnspecClaimCallbackHandlerTest extends BaseCallbackHandlerTest {

    private SettleUnspecClaimCallbackHandler handler;

    private ObjectMapper objectMapper;

    @Mock
    private UserService userService;

    @Mock
    private FeatureToggleService featureToggleService;

    @BeforeEach
    void setup() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        lenient().when(featureToggleService.isEarlyClaimTerminationEnabled()).thenReturn(true);
        handler = new SettleUnspecClaimCallbackHandler(objectMapper, userService, featureToggleService);
    }

    @Test
    void handledEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).containsOnly(SETTLE_CLAIM_UNSPEC);
    }

    @Nested
    class AboutToStartCallback {

        @Test
        void should_return_error_when_early_claim_termination_flag_is_off() {
            when(featureToggleService.isEarlyClaimTerminationEnabled()).thenReturn(false);
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).containsExactly(SettleUnspecClaimCallbackHandler.EVENT_NOT_ALLOWED);
            verifyNoInteractions(userService);
        }

        @Test
        void should_return_no_error_when_early_claim_termination_flag_is_on() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_START);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).isNullOrEmpty();
            verifyNoInteractions(userService);
        }
    }

    @Nested
    class AboutToSubmitCallback {

        @Test
        void should_return_error_and_not_change_case_when_early_claim_termination_flag_is_off() {
            when(featureToggleService.isEarlyClaimTerminationEnabled()).thenReturn(false);
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getErrors()).containsExactly(SettleUnspecClaimCallbackHandler.EVENT_NOT_ALLOWED);
            assertThat(response.getState()).isNull();
            assertThat(response.getData()).isNull();
            verifyNoInteractions(userService);
        }

        @Test
        void should_move_case_to_case_settled_when_triggered_by_caseworker() {
            when(userService.getUserInfo(anyString()))
                .thenReturn(UserInfo.builder().roles(List.of("caseworker-civil-admin")).build());
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            assertThat(response.getState()).isEqualTo(CASE_SETTLED.name());
        }

        @Test
        void should_move_case_to_case_stayed_when_triggered_by_claimant_solicitor() {
            when(userService.getUserInfo(anyString()))
                .thenReturn(UserInfo.builder().roles(List.of("caseworker-civil-solicitor")).build());
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler
                .handle(params);

            CaseData updatedData = objectMapper.convertValue(response.getData(), CaseData.class);
            assertThat(response.getState()).isEqualTo(CASE_STAYED.name());
            assertThat(updatedData.getBusinessProcess().getCamundaEvent())
                .isEqualTo(UNSPEC_CLAIM_SETTLED_NOTIFICATION.name());

            assertThat(updatedData.getPreStayState()).isEqualTo(caseData.getCcdState().toString());
        }
    }

    @Nested
    class SubmittedCallback {

        @Test
        void should_include_header_with_no_next_steps_text() {
            CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
            CallbackParams params = callbackParamsOf(caseData, SUBMITTED);

            SubmittedCallbackResponse response = (SubmittedCallbackResponse) handler.handle(params);

            Assertions.assertTrue(response.getConfirmationHeader().contains("This claim has been marked as settled"));
            Assertions.assertTrue(response.getConfirmationBody().contains("<br />"));
        }
    }
}