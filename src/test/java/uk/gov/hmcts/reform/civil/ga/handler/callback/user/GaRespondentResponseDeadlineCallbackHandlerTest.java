package uk.gov.hmcts.reform.civil.ga.handler.callback.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.ga.client.DashboardApiClient;
import uk.gov.hmcts.reform.civil.ga.handler.GeneralApplicationBaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.DocUploadDashboardNotificationService;
import uk.gov.hmcts.reform.civil.ga.service.GaDashboardNotificationsParamsMapper;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GARespondentResponse;
import uk.gov.hmcts.reform.civil.model.genapplication.GAApplicationType;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.RESPONDENT_RESPONSE_DEADLINE_CHECK;
import static uk.gov.hmcts.reform.civil.enums.CaseState.APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes.VARY_PAYMENT_TERMS_OF_JUDGMENT;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;

@ExtendWith(MockitoExtension.class)
public class GaRespondentResponseDeadlineCallbackHandlerTest extends GeneralApplicationBaseCallbackHandlerTest {

    @Spy
    private ObjectMapper objectMapper = ObjectMapperFactory.instance();

    @InjectMocks
    private GaRespondentResponseDeadlineCallbackHandler handler;
    @Mock
    private GaDashboardNotificationsParamsMapper mapper;
    @Mock
    private DashboardApiClient dashboardApiClient;

    @Mock
    private DocUploadDashboardNotificationService dashboardNotificationService;

    @Test
    void handleEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).contains(RESPONDENT_RESPONSE_DEADLINE_CHECK);
    }

    @Nested
    class AboutToSubmitCallback {
        @BeforeEach
        void setup() {
            when(dashboardApiClient.recordScenario(any(), any(), anyString(), any())).thenReturn(ResponseEntity.of(
                Optional.empty()));
        }

        @Test
        void shouldNotPromiseJudicialReviewWhenDeadlineJobRunsAfterFinalVaryResponse() {
            GeneralApplicationCaseData data = new GeneralApplicationCaseData()
                .ccdCaseReference(123456L)
                .ccdState(APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION)
                .parentClaimantIsApplicant(NO)
                .generalAppType(new GAApplicationType().setTypes(List.of(VARY_PAYMENT_TERMS_OF_JUDGMENT)))
                .generalAppRespondentSolicitors(List.of(element(new GASolicitorDetailsGAspec().setId("claimant"))))
                .respondentsResponses(List.of(element(new GARespondentResponse().setGaRespondentDetails("claimant"))))
                .respondentResponseDeadlineChecked(NO)
                .build();
            CallbackParams params = callbackParamsOf(data, ABOUT_TO_SUBMIT).copy()
                .request(CallbackRequest.builder().caseDetails(CaseDetails.builder().id(123456L).build())
                    .eventId(RESPONDENT_RESPONSE_DEADLINE_CHECK.name()).build());

            AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData()).containsEntry("respondentResponseDeadlineChecked", "Yes");
            verifyNoInteractions(dashboardNotificationService);
        }

        @Test
        void shouldDeleteNotifications_whenInvoked() {
            GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT)
                .copy()
                .request(
                    CallbackRequest.builder().caseDetails(CaseDetails.builder().id(123456L).build())
                        .eventId(RESPONDENT_RESPONSE_DEADLINE_CHECK.name())
                        .build()
                );

            AboutToStartOrSubmitCallbackResponse response =
                (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            assertThat(response.getData()).extracting("respondentResponseDeadlineChecked")
                .isEqualTo("Yes");
            verify(dashboardNotificationService).createResponseDashboardNotification(
                any(),
                eq("RESPONDENT"),
                anyString()
            );
        }
    }
}
