package uk.gov.hmcts.reform.civil.handler;

import org.junit.jupiter.api.BeforeEach;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.hmc.model.messaging.HearingUpdate;
import uk.gov.hmcts.reform.hmc.model.messaging.HmcMessage;
import uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.REVIEW_HEARING_EXCEPTION;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_NEXT_HEARING_DETAILS;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.ADJOURNED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.AWAITING_ACTUALS;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.CANCELLED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.COMPLETED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.EXCEPTION;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.HEARING_REQUESTED;
import static uk.gov.hmcts.reform.hmc.model.messaging.HmcStatus.LISTED;

@ExtendWith(MockitoExtension.class)
class HmcMessageHandlerTest {

    @InjectMocks
    private HmcMessageHandler handler;
    @Mock
    private CoreCaseDataService coreCaseDataService;
    @Mock
    private PaymentsConfiguration paymentsConfiguration;

    @BeforeEach
    void setUp() {
        when(paymentsConfiguration.getSpecSiteId()).thenReturn("AAA6");
    }

    @Test
    void shouldPropagateEventFailureSoMessageCanBeAbandoned() {
        HmcMessage hmcMessage = new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA6")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(LISTED));
        RuntimeException failure = new IllegalStateException("Event failed");
        doThrow(failure).when(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);

        assertThatThrownBy(() -> handler.handleMessage(hmcMessage)).isSameAs(failure);
    }

    @Test
    void shouldNotTriggerEvent_whenMessageRelevantForServiceAndHearingException() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate()
                               .setHmcStatus(EXCEPTION));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, REVIEW_HEARING_EXCEPTION);
    }

    @Test
    void shouldNotTriggerEvent_whenMessageRelevantForServiceNoHearingException() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate()
                               .setHmcStatus(HEARING_REQUESTED));

        handler.handleMessage(hmcMessage);

        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA6AndHMCStatusIsListed() {
        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA6")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(LISTED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA7AndHMCStatusIsListed() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA7")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(LISTED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA6AndHMCStatusIsAwaitingActuals() {
        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA6")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(AWAITING_ACTUALS));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA7AndHMCStatusIsAwaitingActuals() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA7")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(AWAITING_ACTUALS));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA6AndHMCStatusIsCompleted() {
        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA6")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(COMPLETED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA7AndHMCStatusIsCompleted() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA7")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(COMPLETED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA6AndHMCStatusIsCenceled() {
        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA6")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(CANCELLED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA7AndHMCStatusIsCanceled() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA7")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(CANCELLED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA6AndHMCStatusIsAdjourned() {
        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA6")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(ADJOURNED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldTriggerEvent_whenServiceIdIsAAA7AndHMCStatusIsAdjourned() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
                .setCaseId(1234L)
                .setHearingId("HER1234")
                .setHmctsServiceCode("AAA7")
                .setHearingUpdate(new HearingUpdate()
                        .setHmcStatus(ADJOURNED));

        handler.handleMessage(hmcMessage);

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldNotTriggerEvent_whenMessageServiceIdNotRelevant() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        HmcMessage hmcMessage = new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA8")
            .setHearingUpdate(new HearingUpdate()
                               .setHmcStatus(EXCEPTION));

        handler.handleMessage(hmcMessage);

        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldNotResolveTheCaseType_whenTheStatusIsNotActionable() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(HmcStatus.AWAITING_LISTING)));

        // The case type costs a CCD read, so it is only resolved once there is something to raise.
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldNotTriggerAnyEvent_whenTheCaseIsAGeneralApplication() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L))
            .thenReturn(CaseDetails.builder().id(1234L).caseTypeId("GENERALAPPLICATION").build());

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(LISTED)));

        // The GENERALAPPLICATION case type has neither UPDATE_NEXT_HEARING_DETAILS nor
        // REVIEW_HEARING_EXCEPTION, so raising either against it fails. Nothing is raised
        // until GA behaviour is agreed, see DTSCCI-7333.
        verify(coreCaseDataService, never()).triggerEvent(anyLong(), any());
        verify(coreCaseDataService, never()).triggerGeneralApplicationEvent(anyLong(), any());
    }

    @ParameterizedTest
    @EnumSource(value = HmcStatus.class,
        names = {"LISTED", "AWAITING_ACTUALS", "COMPLETED", "CANCELLED", "ADJOURNED", "EXCEPTION"})
    void shouldNotTriggerAnyEvent_forEveryActionableStatus_whenTheCaseIsAGeneralApplication(HmcStatus status) {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L))
            .thenReturn(CaseDetails.builder().id(1234L).caseTypeId("GENERALAPPLICATION").build());

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(status)));

        verify(coreCaseDataService, never()).triggerEvent(anyLong(), any());
        verify(coreCaseDataService, never()).triggerGeneralApplicationEvent(anyLong(), any());
    }

    @Test
    void shouldTriggerAgainstTheMainCase_whenTheCaseIsNotAGeneralApplication() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L))
            .thenReturn(CaseDetails.builder().id(1234L).caseTypeId("CIVIL").build());

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(LISTED)));

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
        verify(coreCaseDataService, never()).triggerGeneralApplicationEvent(anyLong(), any());
    }

    @Test
    void shouldFallBackToTheMainCase_whenTheCaseTypeCannotBeResolved() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L)).thenThrow(new RuntimeException("ccd unavailable"));

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(LISTED)));

        verify(coreCaseDataService).triggerEvent(1234L, UPDATE_NEXT_HEARING_DETAILS);
    }

    @Test
    void shouldNotRaiseTheExceptionEvent_whenTheCaseIsAGeneralApplication() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L))
            .thenReturn(CaseDetails.builder().id(1234L).caseTypeId("GENERALAPPLICATION").build());

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(EXCEPTION)));

        verify(coreCaseDataService, never()).triggerEvent(anyLong(), any());
        verify(coreCaseDataService, never()).triggerGeneralApplicationEvent(anyLong(), any());
    }

    @Test
    void shouldStillRaiseTheExceptionEvent_whenTheCaseIsAMainClaim() {
        when(paymentsConfiguration.getSiteId()).thenReturn("AAA7");
        when(coreCaseDataService.getCase(1234L))
            .thenReturn(CaseDetails.builder().id(1234L).caseTypeId("CIVIL").build());

        handler.handleMessage(new HmcMessage()
            .setCaseId(1234L)
            .setHearingId("HER1234")
            .setHmctsServiceCode("AAA7")
            .setHearingUpdate(new HearingUpdate().setHmcStatus(EXCEPTION)));

        verify(coreCaseDataService).triggerEvent(1234L, REVIEW_HEARING_EXCEPTION);
    }

}
