package uk.gov.hmcts.reform.civil.ga.handler.callback.user;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.ga.handler.GeneralApplicationBaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.DocUploadDashboardNotificationService;
import uk.gov.hmcts.reform.civil.ga.service.GaForLipService;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;

import java.time.LocalDateTime;

import static java.time.format.DateTimeFormatter.ISO_DATE_TIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.NON_LIVE_STATES;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.APPLICATION_PROCEEDS_IN_HERITAGE;
import static uk.gov.hmcts.reform.civil.enums.CaseState.APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION;
import static uk.gov.hmcts.reform.civil.enums.CaseState.PROCEEDS_IN_HERITAGE;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;

@ExtendWith(MockitoExtension.class)
class ApplicationProceedsInHeritageEventCallbackHandlerTest extends GeneralApplicationBaseCallbackHandlerTest {

    @Mock
    GaForLipService gaForLipService;
    @Mock
    private Time time;
    @Mock
    private DocUploadDashboardNotificationService dashboardNotificationService;

    @Spy
    private ObjectMapper objectMapper = ObjectMapperFactory.instance();

    @Spy
    private CaseDetailsConverter caseDetailsConverter = new CaseDetailsConverter(objectMapper);

    @InjectMocks
    private ApplicationProceedsInHeritageEventCallbackHandler handler;

    @Test
    void handleEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).contains(APPLICATION_PROCEEDS_IN_HERITAGE);
    }

    @Nested
    class AboutToSubmitCallback {

        private LocalDateTime localDateTime;

        @BeforeEach
        void setup() {
            localDateTime = LocalDateTime.now();
        }

        @ParameterizedTest(name = "The application is in {0} state")
        @EnumSource(value = CaseState.class)
        void shouldRespondWithStateChangedWhenApplicationIsLive(CaseState state) {
            if (!NON_LIVE_STATES.contains(state)) {
                when(time.now()).thenReturn(localDateTime);
                when(gaForLipService.isGaForLip(any())).thenReturn(false);
            }

            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder()
                .ccdCaseReference(1234L)
                .ccdState(state).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            if (!NON_LIVE_STATES.contains(state)) {
                assertThat(response.getErrors()).isNull();
                assertThat(response.getState()).isEqualTo(PROCEEDS_IN_HERITAGE.toString());
                assertThat(response.getData()).extracting("businessProcess").extracting("status").isEqualTo("FINISHED");
                assertThat(response.getData()).extracting("businessProcess").extracting("camundaEvent").isEqualTo(
                    "APPLICATION_PROCEEDS_IN_HERITAGE");
                assertThat(response.getData()).containsEntry(
                    "applicationTakenOfflineDate",
                    localDateTime.format(ISO_DATE_TIME)
                );
            } else {
                assertThat(response).isEqualTo(AboutToStartOrSubmitCallbackResponse.builder().build());
            }
        }

        @Test
        void shouldNotifyRespondentRoleOnceWhenOnlySecondRespondentIsLip() {
            var localHandler = new ApplicationProceedsInHeritageEventCallbackHandler(
                objectMapper, new GaForLipService(), dashboardNotificationService, time);
            var data = new GeneralApplicationCaseData().ccdCaseReference(1234L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION)
                .isMultiParty(YES).isGaApplicantLip(NO).isGaRespondentOneLip(NO).isGaRespondentTwoLip(YES)
                .build();
            when(time.now()).thenReturn(localDateTime);

            var response = (AboutToStartOrSubmitCallbackResponse) localHandler.handle(callbackParamsOf(data, ABOUT_TO_SUBMIT));

            assertThat(response.getState()).isEqualTo(PROCEEDS_IN_HERITAGE.name());
            verify(dashboardNotificationService).createOfflineResponseDashboardNotification(any(), eq("RESPONDENT"), anyString());
            verifyNoMoreInteractions(dashboardNotificationService);
        }

        @Test
        void shouldThrowNotificationTwiceWhenCaseIsLipVsLip() {
            when(gaForLipService.isGaForLip(any())).thenReturn(true);
            when(gaForLipService.isLipApp(any())).thenReturn(true);
            when(gaForLipService.hasLipRespondent(any())).thenReturn(true);
            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder()
                .ccdCaseReference(1234L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            verify(dashboardNotificationService, times(2))
                .createOfflineResponseDashboardNotification(any(), any(), anyString());
            assertThat(response).isNotNull();
        }

        @Test
        void shouldNotSendAnyDashboardNotificationsWhenLRvsLR() {
            when(gaForLipService.isGaForLip(any())).thenReturn(false);
            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder()
                .ccdCaseReference(1234L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            verifyNoInteractions(dashboardNotificationService);

            assertThat(response).isNotNull();
        }

        @Test
        void shouldThrowNotificationApplicationWhenItisLipCaseAndLipApplicant() {
            when(gaForLipService.isGaForLip(any())).thenReturn(true);
            when(gaForLipService.isLipApp(any())).thenReturn(true);
            when(gaForLipService.hasLipRespondent(any())).thenReturn(false);
            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder()
                .ccdCaseReference(1234L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            verify(dashboardNotificationService).createOfflineResponseDashboardNotification(any(), any(), anyString());
            assertThat(response).isNotNull();
        }

        @Test
        void shouldThrowNotificationOnlyOnceToLipApplicant() {
            when(gaForLipService.isGaForLip(any())).thenReturn(true);
            when(gaForLipService.isLipApp(any())).thenReturn(true);
            when(gaForLipService.hasLipRespondent(any())).thenReturn(false);
            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder()
                .ccdCaseReference(1234L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION).build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            verify(dashboardNotificationService).createOfflineResponseDashboardNotification(any(), any(), anyString());
            assertThat(response).isNotNull();
        }
    }
}
