package uk.gov.hmcts.reform.civil.handler.event;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import feign.Request;
import feign.codec.DecodeException;
import org.camunda.bpm.client.task.ExternalTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Captor;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.slf4j.LoggerFactory;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.event.HearingNoticeSchedulerTaskEvent;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeApplication;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAHearingNoticeDetail;
import uk.gov.hmcts.reform.civil.ga.service.hearings.GaHearingNoticeDetailMapper;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.handler.tasks.variables.HearingNoticeMessageVars;
import uk.gov.hmcts.reform.civil.handler.tasks.variables.HearingNoticeSchedulerVars;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;
import uk.gov.hmcts.reform.hmc.exception.HmcException;
import uk.gov.hmcts.reform.hmc.model.hearing.CaseDetailsHearing;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDaySchedule;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingDetails;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingGetResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingRequestDetails;
import uk.gov.hmcts.reform.hmc.model.hearing.HearingResponse;
import uk.gov.hmcts.reform.hmc.model.hearing.ListAssistCaseStatus;
import uk.gov.hmcts.reform.hmc.model.hearing.PartyDetailsModel;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.HearingDay;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotified;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedResponse;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedResponses;
import uk.gov.hmcts.reform.hmc.model.unnotifiedhearings.PartiesNotifiedServiceData;
import uk.gov.hmcts.reform.hmc.service.HearingsService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.HEARING_SCHEDULED_GA;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
class HearingNoticeSchedulerEventHandlerTest {

    @Mock
    private ExternalTask mockTask;

    @Mock
    private UserService userService;

    @Mock
    private CamundaRuntimeClient camundaRuntimeClient;

    @Mock
    private HearingsService hearingsService;

    @Mock
    private ObjectMapper mapper;

    @Mock
    private SystemUpdateUserConfiguration userConfig;

    @Mock
    private CoreCaseDataService coreCaseDataService;

    @Mock
    private GaHearingNoticeDetailMapper gaHearingNoticeDetailMapper;

    @Mock
    private CaseDetailsConverter caseDetailsConverter;

    @Mock
    private PaymentsConfiguration paymentsConfiguration;

    @Captor
    private ArgumentCaptor<Map<String, Object>> mapCaptor;

    @InjectMocks
    private HearingNoticeSchedulerEventHandler handler;

    static final String VENUE_ID = "00000";
    static final Integer VERSION = 1;
    static final String SERVICE_ID_KEY = "serviceId";
    static final String HEARING_ID = "hearing-id-1";
    static final String CASE_ID = "1111111111111111";
    static final String SERVICE_ID = "AAA7";
    static final String AUTH_TOKEN = "mock_token";
    static final LocalDateTime HEARING_DATE = LocalDateTime.of(2030, 1, 1, 12, 0, 0);
    static final LocalDateTime RECEIVED_DATETIME = LocalDateTime.of(2029, 12, 1, 12, 0, 0);
    static final String MESSAGE_ID = "NOTIFY_HEARING_PARTIES";

    @BeforeEach
    void init() {
        when(mockTask.getVariable(SERVICE_ID_KEY)).thenReturn(SERVICE_ID);
        when(userService.getAccessToken(anyString(), anyString())).thenReturn(AUTH_TOKEN);
        when(userService.getUserInfo(anyString())).thenReturn(UserInfo.builder().uid("test-id").build());
        when(userConfig.getUserName()).thenReturn("");
        when(userConfig.getPassword()).thenReturn("");
        when(coreCaseDataService.getCase(anyLong())).thenReturn(mock(CaseDetails.class));
    }

    @Test
    void isAllowedState_shouldReturnFalse_whenCaseStateIsDisallowed() {
        for (CaseState disallowedState : new CaseState[]{
            CaseState.CASE_SETTLED,
            CaseState.PROCEEDS_IN_HERITAGE_SYSTEM,
            CaseState.CASE_STAYED,
            CaseState.CASE_DISCONTINUED,
            CaseState.CASE_DISMISSED,
            CaseState.CLOSED,
            CaseState.All_FINAL_ORDERS_ISSUED
        }) {
            boolean result = invokeIsAllowedState(disallowedState.name());
            assertFalse(result, "Disallowed state should return false: " + disallowedState);
        }
    }

    @Test
    void isAllowedState_shouldReturnFalse_whenCaseStateIsInvalid() {
        assertFalse(invokeIsAllowedState("INVALID_STATE"), "Invalid state should return false");
    }

    @Test
    void isAllowedState_shouldReturnTrue_whenCaseStateIsAllowed() {
        assertTrue(invokeIsAllowedState("CASE_PROGRESSION"), "Allowed state should return true");
    }

    private boolean invokeIsAllowedState(String state) {
        // Helper to call the private static method using reflection
        try {
            var method = HearingNoticeSchedulerEventHandler.class.getDeclaredMethod(
                "isAllowedState", String.class, String.class
            );
            method.setAccessible(true);
            return (boolean) method.invoke(null, state, "test-case-ref");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void shouldDispatchExpectedCamundaMessage_whenHearingIsInListedStatusAndPartiesNotifiedResponsesIsEmpty() {
        when(mapper.convertValue(any(), eq(HearingNoticeMessageVars.class))).thenReturn(
            new HearingNoticeMessageVars()
                .setCaseId(CASE_ID)
                .setHearingId(HEARING_ID)
                .setTriggeredViaScheduler(true));
        when(hearingsService.getHearingResponse(anyString(), anyString())).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString())).thenReturn(
            new PartiesNotifiedResponses());

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CASE_PROGRESSION")
            .build();

        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        Map<String, Object> expectedVars = new HearingNoticeMessageVars()
            .setCaseId(CASE_ID)
            .setHearingId(HEARING_ID)
            .setTriggeredViaScheduler(true).toMap(mapper);
        verify(camundaRuntimeClient, times(1)).correlateStartMessage(MESSAGE_ID, null, expectedVars);
    }

    @ParameterizedTest
    @EnumSource(value = ListAssistCaseStatus.class, names = "LISTED", mode = EnumSource.Mode.EXCLUDE)
    void shouldNotDispatchCamundaMessage_whenHearingIsNotInListedStatus(ListAssistCaseStatus hearingStatus) {
        HearingNoticeSchedulerVars hearingNoticeSchedulerVars = new HearingNoticeSchedulerVars();
        hearingNoticeSchedulerVars.setServiceId(SERVICE_ID);
        hearingNoticeSchedulerVars.setDispatchedHearingIds(List.of());
        when(mapper.convertValue(any(), eq(HearingNoticeSchedulerVars.class))).thenReturn(hearingNoticeSchedulerVars);
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(hearingStatus));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of()));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1))
            .updatePartiesNotifiedResponse(
                AUTH_TOKEN,
                HEARING_ID,
                VERSION,
                RECEIVED_DATETIME,
                new PartiesNotified()
                    .setServiceData(new PartiesNotifiedServiceData().setHearingNoticeGenerated(false))
            );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(eq(MESSAGE_ID), any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = ListAssistCaseStatus.class, names = "LISTED", mode = EnumSource.Mode.EXCLUDE)
    void shouldSkipPartiesNotifiedPut_whenNonListedHearingAlreadyNotified(ListAssistCaseStatus hearingStatus) {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(createHearing(hearingStatus));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME),
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION + 1)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.plusDays(1)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verifyNoInteractions(camundaRuntimeClient, coreCaseDataService);
    }

    @ParameterizedTest
    @EnumSource(value = ListAssistCaseStatus.class, names = "LISTED", mode = EnumSource.Mode.EXCLUDE)
    void shouldAcknowledgeNonListedHearing_whenResponseIsNewer(ListAssistCaseStatus hearingStatus) {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(createHearing(hearingStatus));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.minusDays(1)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService).updatePartiesNotifiedResponse(
            AUTH_TOKEN, HEARING_ID, VERSION, RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(new PartiesNotifiedServiceData()));
        verifyNoInteractions(camundaRuntimeClient, coreCaseDataService);
    }

    @ParameterizedTest
    @EnumSource(value = ListAssistCaseStatus.class, names = "LISTED", mode = EnumSource.Mode.EXCLUDE)
    void shouldAcknowledgeNonListedHearing_whenOnlyDifferentVersionWasNotified(ListAssistCaseStatus hearingStatus) {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(createHearing(hearingStatus));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION - 1)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.plusDays(1)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService).updatePartiesNotifiedResponse(
            AUTH_TOKEN, HEARING_ID, VERSION, RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(new PartiesNotifiedServiceData()));
        verifyNoInteractions(camundaRuntimeClient, coreCaseDataService);
    }

    @Test
    void shouldNotAcknowledgeNonListedHearing_whenExistingAcknowledgementsCannotBeRetrieved() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID))
            .thenReturn(createHearing(ListAssistCaseStatus.CLOSED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID))
            .thenThrow(new HmcException(new RuntimeException("HMC unavailable")));

        assertDoesNotThrow(() -> handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID)));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verifyNoInteractions(camundaRuntimeClient, coreCaseDataService);
    }

    @Test
    void shouldDispatchCamundaMessage_whenHearingVenueDoesNotMatchLatestPartiesNotifiedResponseHearingDate() {
        HearingNoticeSchedulerVars schedulerVars = new HearingNoticeSchedulerVars();
        schedulerVars.setServiceId(SERVICE_ID);
        schedulerVars.setDispatchedHearingIds(new ArrayList<>());
        when(mapper.convertValue(any(), eq(HearingNoticeSchedulerVars.class))).thenReturn(schedulerVars);
        when(mapper.convertValue(any(), eq(HearingNoticeMessageVars.class))).thenReturn(
            new HearingNoticeMessageVars()
                .setCaseId(CASE_ID)
                .setHearingId(HEARING_ID)
                .setTriggeredViaScheduler(true));
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setServiceData(new PartiesNotifiedServiceData()
                                     .setDays(List.of(new HearingDay()
                                                       .setHearingStartDateTime(LocalDateTime.of(2030, 6, 6, 12, 0, 0))))
                                     .setHearingLocation(VENUE_ID)))));

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CASE_PROGRESSION")
            .build();

        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        Map<String, Object> expectedVars = new HearingNoticeMessageVars().setCaseId(CASE_ID)
            .setHearingId(HEARING_ID).setTriggeredViaScheduler(true).toMap(mapper);
        verify(camundaRuntimeClient, times(1)).correlateStartMessage(MESSAGE_ID, null, expectedVars);
    }

    @Test
    void shouldDispatchCamundaMessage_whenHearingVenueDoesNotMatchLatestPartiesNotifiedResponseHearingVenue() {
        HearingNoticeSchedulerVars schedulerVars = new HearingNoticeSchedulerVars();
        schedulerVars.setServiceId(SERVICE_ID);
        schedulerVars.setDispatchedHearingIds(new ArrayList<>());
        when(mapper.convertValue(any(), eq(HearingNoticeSchedulerVars.class))).thenReturn(schedulerVars);
        when(mapper.convertValue(any(), eq(HearingNoticeMessageVars.class))).thenReturn(
            new HearingNoticeMessageVars()
                .setCaseId(CASE_ID)
                .setHearingId(HEARING_ID)
                .setTriggeredViaScheduler(true));
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setServiceData(new PartiesNotifiedServiceData()
                                     .setDays(List.of(new HearingDay()
                                                       .setHearingStartDateTime(HEARING_DATE)))
                                     .setHearingLocation("111111")))));

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CASE_PROGRESSION")
            .build();

        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        Map<String, Object> expectedVars = new HearingNoticeMessageVars()
            .setCaseId(CASE_ID)
            .setHearingId(HEARING_ID)
            .setTriggeredViaScheduler(true).toMap(mapper);
        verify(camundaRuntimeClient, times(1)).correlateStartMessage(MESSAGE_ID, null, expectedVars);
    }

    @Test
    void shouldAcknowledgeHearing_whenHearingDataMatchesLatestHearingResponseDataButNotificationVersionIsMissing() {
        HearingNoticeSchedulerVars hearingNoticeSchedulerVars = new HearingNoticeSchedulerVars();
        hearingNoticeSchedulerVars.setServiceId(SERVICE_ID);
        hearingNoticeSchedulerVars.setDispatchedHearingIds(List.of());
        when(mapper.convertValue(any(), eq(HearingNoticeSchedulerVars.class))).thenReturn(hearingNoticeSchedulerVars);

        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));

        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setResponseReceivedDateTime(LocalDateTime.now())
                    .setServiceData(new PartiesNotifiedServiceData()
                                     .setDays(List.of(new HearingDay()
                                                       .setHearingStartDateTime(HEARING_DATE)
                                                       .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                                     .setHearingLocation(VENUE_ID)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            AUTH_TOKEN,
            HEARING_ID,
            VERSION,
            RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(
                new PartiesNotifiedServiceData()
                    .setDays(List.of(new HearingDay()
                        .setHearingStartDateTime(HEARING_DATE)
                        .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                    .setHearingLocation(VENUE_ID)
            )
        );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(eq(MESSAGE_ID), any(), any());
    }

    @Test
    void shouldSkipPartiesNotifiedPut_whenHearingIsListedAndAlreadyNotifiedWithUnchangedData() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        // responseReceivedDateTime == RECEIVED_DATETIME: HMC has already accepted the notification
        // for the current hearing version; data (days + venue) is unchanged, so the guard fires.
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME)
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE)
                            .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                        .setHearingLocation(VENUE_ID)))));

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CASE_PROGRESSION")
            .build();
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    @Test
    void shouldNotDispatchCamundaMessage_whenChangedHearingIsAlreadyNotifiedForCurrentResponse() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME)
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE.plusDays(1))
                            .setHearingEndDateTime(HEARING_DATE.plusDays(1).plusHours(1))))
                        .setHearingLocation(VENUE_ID)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    @Test
    void shouldNotDispatchCamundaMessage_whenCurrentVersionIsAlreadyNotifiedButLatestResponseIsDifferentVersion() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME)
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE)
                            .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                        .setHearingLocation(VENUE_ID)),
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION - 1)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.plusDays(1))
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE.plusDays(1))
                            .setHearingEndDateTime(HEARING_DATE.plusDays(1).plusHours(1))))
                        .setHearingLocation(VENUE_ID))
            )));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldAcknowledgeHearing_whenHearingDataMatchesAndSameVersionHasNewerResponseDate() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.minusDays(1))
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE)
                            .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                        .setHearingLocation(VENUE_ID)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            AUTH_TOKEN,
            HEARING_ID,
            VERSION,
            RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(
                new PartiesNotifiedServiceData()
                    .setDays(List.of(new HearingDay()
                        .setHearingStartDateTime(HEARING_DATE)
                        .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                    .setHearingLocation(VENUE_ID)
            )
        );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    @Test
    void shouldAcknowledgeHearing_whenHearingDataMatchesAndNotificationVersionIsOlder() {
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION - 1)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.minusDays(1))
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE)
                            .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                        .setHearingLocation(VENUE_ID)))));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            AUTH_TOKEN,
            HEARING_ID,
            VERSION,
            RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(
                new PartiesNotifiedServiceData()
                    .setDays(List.of(new HearingDay()
                        .setHearingStartDateTime(HEARING_DATE)
                        .setHearingEndDateTime(HEARING_DATE.plusHours(1))))
                    .setHearingLocation(VENUE_ID)
            )
        );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    @Test
    void shouldAcknowledgeHearingWithoutNotice_whenHearingIsListedAndPartiesNotifiedIsNullAndCaseStateIsDisallowed() {
        when(hearingsService.getHearingResponse(anyString(), anyString())).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString())).thenReturn(
            new PartiesNotifiedResponses());

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CLOSED")
            .build();

        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            AUTH_TOKEN,
            HEARING_ID,
            VERSION,
            RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(new PartiesNotifiedServiceData())
        );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(eq(MESSAGE_ID), any(), any());
    }

    @Test
    void shouldSwallowException_whenProcessHearingThrows() {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenThrow(new RuntimeException("HMC unavailable"));

        // handle() must not propagate the exception; the catch block should absorb it.
        assertDoesNotThrow(() -> handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID)));
    }

    @Test
    void shouldLogFullCauseChain_whenHmcResponseCannotBeDecoded() {
        InvalidFormatException jacksonCause = InvalidFormatException.from(
            null, "Invalid listing status", "UNRECOGNISED", ListAssistCaseStatus.class);
        jacksonCause.prependPath(HearingResponse.class, "laCaseStatus");
        jacksonCause.prependPath(HearingGetResponse.class, "hearingResponse");
        Request request = Request.create(
            Request.HttpMethod.GET, "/hearings/" + HEARING_ID, Map.of(), null, null, null);
        HmcException failure = new HmcException(new DecodeException(
            200, "Error decoding HMC response", request, jacksonCause));
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenThrow(failure);

        Logger logger = (Logger) LoggerFactory.getLogger(HearingNoticeSchedulerEventHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertDoesNotThrow(() -> handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID)));

            assertThat(appender.list).hasSize(1);
            ILoggingEvent logEvent = appender.list.getFirst();
            assertThat(logEvent.getLevel()).isEqualTo(Level.ERROR);
            assertThat(logEvent.getFormattedMessage()).isEqualTo(
                "Processing hearingId [" + HEARING_ID + "] failed due to error: " + HmcException.MESSAGE_TEMPLATE);
            assertThat(logEvent.getThrowableProxy()).isInstanceOf(ThrowableProxy.class);
            assertThat(((ThrowableProxy) logEvent.getThrowableProxy()).getThrowable()).isSameAs(failure);
            assertThat(ThrowableProxyUtil.asString(logEvent.getThrowableProxy()))
                .contains(DecodeException.class.getName(), InvalidFormatException.class.getName(),
                          "through reference chain", "[\"hearingResponse\"]", "[\"laCaseStatus\"]");
            verifyNoInteractions(camundaRuntimeClient, coreCaseDataService);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void shouldSkipPartiesNotifiedPut_whenListedDisallowedCaseAlreadyNotifiedForCurrentVersion() {
        // Hearing data has CHANGED (different days than the stored notification) so we won't
        // return at the "not changed" guard, but HMC already has a record with
        // responseReceivedDateTime == hmcReceivedDateTime, so the fail-fast guard fires.
        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setRequestVersion(VERSION)
                    .setResponseReceivedDateTime(RECEIVED_DATETIME)
                    .setServiceData(new PartiesNotifiedServiceData()
                        .setDays(List.of(new HearingDay()
                            .setHearingStartDateTime(HEARING_DATE.plusDays(7))
                            .setHearingEndDateTime(HEARING_DATE.plusDays(7).plusHours(1))))
                        .setHearingLocation(VENUE_ID)))));

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CLOSED")
            .build();
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(any(), any(), anyInt(), any(), any());
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    @Test
    void shouldUseExistingServiceData_whenListedDisallowedCaseNotYetNotifiedForCurrentVersion() {
        // Hearing data has changed, so the unchanged-hearing branch does not run.
        // The stored responseReceivedDateTime is BEFORE hmcReceivedDateTime, so the guard
        // does not fire and we proceed to notifyHmc using the existing serviceData.
        PartiesNotifiedServiceData existingServiceData = new PartiesNotifiedServiceData()
            .setHearingNoticeGenerated(true)
            .setDays(List.of(new HearingDay()
                .setHearingStartDateTime(HEARING_DATE.plusDays(7))
                .setHearingEndDateTime(HEARING_DATE.plusDays(7).plusHours(1))))
            .setHearingLocation(VENUE_ID);

        when(hearingsService.getHearingResponse(AUTH_TOKEN, HEARING_ID)).thenReturn(
            createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(AUTH_TOKEN, HEARING_ID)).thenReturn(
            new PartiesNotifiedResponses().setResponses(List.of(
                new PartiesNotifiedResponse()
                    .setResponseReceivedDateTime(RECEIVED_DATETIME.minusDays(1))
                    .setServiceData(existingServiceData))));

        CaseDetails mockCaseDetails = CaseDetails.builder()
            .id(Long.parseLong(CASE_ID))
            .state("CLOSED")
            .build();
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(mockCaseDetails);

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            AUTH_TOKEN,
            HEARING_ID,
            VERSION,
            RECEIVED_DATETIME,
            new PartiesNotified().setServiceData(existingServiceData)
        );
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(any(), any(), any());
    }

    private HearingGetResponse createHearing(ListAssistCaseStatus hearingStatus) {
        PartyDetailsModel partyDetailsModel = new PartyDetailsModel();
        return new HearingGetResponse()
            .setHearingDetails(new HearingDetails())
            .setRequestDetails(new HearingRequestDetails()
                                .setVersionNumber(VERSION.longValue()))
            .setCaseDetails(new CaseDetailsHearing().setCaseRef(HearingNoticeSchedulerEventHandlerTest.CASE_ID))
            .setPartyDetails(List.of(partyDetailsModel))
            .setHearingResponse(
                new HearingResponse()
                    .setReceivedDateTime(RECEIVED_DATETIME)
                    .setLaCaseStatus(hearingStatus)
                    .setHearingDaySchedule(List.of(
                        new HearingDaySchedule()
                            .setHearingStartDateTime(HEARING_DATE)
                            .setHearingEndDateTime(HEARING_DATE.plusHours(1))
                            .setHearingVenueId(VENUE_ID)
                    )));
    }

    @Test
    void shouldRaiseTheGeneralApplicationEvent_whenTheListedCaseIsAGeneralApplication() {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenReturn(createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString()))
            .thenReturn(new PartiesNotifiedResponses());
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("GENERALAPPLICATION").state("LISTING_FOR_A_HEARING").build());
        when(paymentsConfiguration.getSiteId()).thenReturn(SERVICE_ID);
        GAHearingNoticeDetail detail = new GAHearingNoticeDetail();
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeDetail(any(), anyString(), anyString()))
            .thenReturn(detail);
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeApplication(any()))
            .thenReturn(new GAHearingNoticeApplication());

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        // The notice needs both halves: the hearing logistics from HMC, and the application part
        // derived from the application itself because nobody fills the Schedule hearing form.
        verify(coreCaseDataService).triggerGeneralApplicationEvent(
            eq(Long.parseLong(CASE_ID)), eq(HEARING_SCHEDULED_GA), mapCaptor.capture());
        assertThat(mapCaptor.getValue())
            .containsEntry("gaHearingNoticeDetail", detail)
            .containsKey("gaHearingNoticeApplication");
        // The main case notice workflow raises events GENERALAPPLICATION does not have.
        verify(camundaRuntimeClient, times(0)).correlateStartMessage(eq(MESSAGE_ID), any(), any());
    }

    @Test
    void shouldAcknowledgeToHmc_afterRaisingTheGeneralApplicationEvent() {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenReturn(createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString()))
            .thenReturn(new PartiesNotifiedResponses());
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("GENERALAPPLICATION").state("ORDER_MADE").build());
        when(paymentsConfiguration.getSiteId()).thenReturn(SERVICE_ID);
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeDetail(any(), anyString(), anyString()))
            .thenReturn(new GAHearingNoticeDetail());
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeApplication(any()))
            .thenReturn(new GAHearingNoticeApplication());

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            eq(AUTH_TOKEN), eq(HEARING_ID), eq(VERSION), eq(RECEIVED_DATETIME), any(PartiesNotified.class));
    }

    @Test
    void shouldNotAcknowledgeToHmc_whenTheGeneralApplicationEventFails() {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenReturn(createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString()))
            .thenReturn(new PartiesNotifiedResponses());
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("GENERALAPPLICATION").state("ORDER_MADE").build());
        when(paymentsConfiguration.getSiteId()).thenReturn(SERVICE_ID);
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeDetail(any(), anyString(), anyString()))
            .thenThrow(new IllegalStateException("HMC hearing response has no listed start day"));

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        // Leaving parties notified alone makes HMC resend, so the next poll retries rather than
        // acknowledging a hearing whose notice was never produced.
        verify(hearingsService, times(0)).updatePartiesNotifiedResponse(
            anyString(), anyString(), anyInt(), any(), any());
        verify(coreCaseDataService, times(0)).triggerGeneralApplicationEvent(anyLong(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"APPLICATION_SUBMITTED_AWAITING_JUDICIAL_DECISION", "APPLICATION_DISMISSED",
        "AWAITING_APPLICATION_PAYMENT", "AWAITING_RESPONDENT_RESPONSE", "APPLICATION_CLOSED"})
    void shouldAcknowledgeWithoutRaisingTheEvent_whenTheGeneralApplicationStateCannotScheduleAHearing(
        String state) {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenReturn(createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString()))
            .thenReturn(new PartiesNotifiedResponses());
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("GENERALAPPLICATION").state(state).build());

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        // HEARING_SCHEDULED_GA only fires from LISTING_FOR_A_HEARING or ORDER_MADE. Raising it
        // elsewhere is rejected, and not acknowledging would make HMC resend forever.
        verify(coreCaseDataService, times(0)).triggerGeneralApplicationEvent(anyLong(), any(), any());
        verify(hearingsService, times(1)).updatePartiesNotifiedResponse(
            eq(AUTH_TOKEN), eq(HEARING_ID), eq(VERSION), eq(RECEIVED_DATETIME), any(PartiesNotified.class));
    }

    @Test
    void shouldRunTheNoticePathWithoutCallingHmcAtAll_whenTheHearingIsSupplied() {
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("GENERALAPPLICATION").state("ORDER_MADE").build());
        when(paymentsConfiguration.getSiteId()).thenReturn(SERVICE_ID);
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeDetail(any(), anyString(), anyString()))
            .thenReturn(new GAHearingNoticeDetail());
        when(gaHearingNoticeDetailMapper.mapToHearingNoticeApplication(any()))
            .thenReturn(new GAHearingNoticeApplication());

        handler.processSuppliedHearing(HEARING_ID, createHearing(ListAssistCaseStatus.LISTED));

        // HMC holds no such hearing, so neither the fetch, the dedupe read nor the acknowledgement
        // may be attempted. Each would fail with a 400 and abandon the run.
        verifyNoInteractions(hearingsService);
        verify(coreCaseDataService).triggerGeneralApplicationEvent(
            eq(Long.parseLong(CASE_ID)), eq(HEARING_SCHEDULED_GA), any());
    }

    @Test
    void shouldRejectASuppliedHearing_whenTheCaseIsNotAGeneralApplication() {
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("CIVIL").state("HEARING_READINESS").build());

        assertThatThrownBy(() -> handler.processSuppliedHearing(
            HEARING_ID, createHearing(ListAssistCaseStatus.LISTED)))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("only for a general application");

        verify(coreCaseDataService, times(0)).triggerGeneralApplicationEvent(anyLong(), any(), any());
    }

    @Test
    void shouldStillUseTheMainCaseWorkflow_whenTheListedCaseIsAMainClaim() {
        when(hearingsService.getHearingResponse(anyString(), anyString()))
            .thenReturn(createHearing(ListAssistCaseStatus.LISTED));
        when(hearingsService.getPartiesNotifiedResponses(anyString(), anyString()))
            .thenReturn(new PartiesNotifiedResponses());
        when(coreCaseDataService.getCase(Long.parseLong(CASE_ID))).thenReturn(
            CaseDetails.builder().id(Long.parseLong(CASE_ID))
                .caseTypeId("CIVIL").state("HEARING_READINESS").build());

        handler.handle(new HearingNoticeSchedulerTaskEvent(HEARING_ID));

        verify(camundaRuntimeClient).correlateStartMessage(eq(MESSAGE_ID), any(), any());
        verify(coreCaseDataService, times(0)).triggerGeneralApplicationEvent(anyLong(), any(), any());
    }
}
