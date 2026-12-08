package uk.gov.hmcts.reform.civil.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import feign.Request;
import feign.Response;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.CaseEventDetail;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.InvalidHearingNoticeProcessed;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;
import uk.gov.hmcts.reform.civil.service.hearingnotice.InvalidHearingNoticeService;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.CaseDetailsBuilder;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.CoreCaseEventDataService;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

import java.util.List;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.END_BUSINESS_PROCESS;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.INVALID_HEARING_NOTICE;

@ExtendWith(MockitoExtension.class)
class EndBusinessProcessTaskHandlerTest {

    private static final String CASE_ID = "1234";
    public static final String PROCESS_INSTANCE_ID = "processInstanceId";
    private static final String EVENT_DESCRIPTION = "Hearing notice skipped: " + PROCESS_INSTANCE_ID;

    @Mock
    private ExternalTask mockExternalTask;

    @Mock
    private ExternalTaskService externalTaskService;

    @Mock
    private CoreCaseDataService coreCaseDataService;

    @Mock
    private CamundaRuntimeClient camundaRuntimeClient;

    @Mock
    private CoreCaseEventDataService coreCaseEventDataService;

    @Mock
    private InvalidHearingNoticeService invalidHearingNoticeService;

    private EndBusinessProcessTaskHandler handler;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        CaseDetailsConverter caseDetailsConverter = new CaseDetailsConverter(objectMapper);
        EventProperties eventProperties = new EventProperties();
        eventProperties.setRetryCount(3);
        handler = new EndBusinessProcessTaskHandler(
            new ExternalTaskCompletionService(),
            eventProperties,
            coreCaseDataService,
            caseDetailsConverter,
            objectMapper,
            camundaRuntimeClient,
            coreCaseEventDataService,
            invalidHearingNoticeService
        );
        lenient().when(mockExternalTask.getTopicName()).thenReturn("test");
        lenient().when(mockExternalTask.getProcessInstanceId()).thenReturn(PROCESS_INSTANCE_ID);
        lenient().when(mockExternalTask.getRetries()).thenReturn(null);

        lenient().when(mockExternalTask.getAllVariables())
            .thenReturn(Map.of(
                "caseId", CASE_ID,
                "caseEvent", END_BUSINESS_PROCESS
            ));
    }

    @Test
    void shouldNotTriggerEndBusinessProcessCCDEvent_whenCalledMoreThanOnceInSequence() {
        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.FINISHED))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);

        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);

        CaseDataContent caseDataContentWithFinishedStatus = getCaseDataContent(caseDetails, startEventResponse);

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService).startUpdate(CASE_ID, END_BUSINESS_PROCESS);
        verify(coreCaseDataService, never()).submitUpdate(CASE_ID, caseDataContentWithFinishedStatus);
        verify(externalTaskService, never()).handleFailure(
            any(ExternalTask.class),
            anyString(),
            anyString(),
            anyInt(),
            anyLong()
        );
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldTriggerEndBusinessProcessCCDEventAndUpdateBusinessProcessStatusToFinished_whenCalled(boolean flagAbsent) {
        if (!flagAbsent) {
            when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
                "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS, "hearingNoticeSkipped", false));
        }
        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);

        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);
        when(coreCaseDataService.submitUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService).startUpdate(CASE_ID, END_BUSINESS_PROCESS);
        verify(coreCaseDataService).submitUpdate(CASE_ID, getCaseDataContent(caseDetails, startEventResponse));
        verify(coreCaseDataService, never()).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verifyNoInteractions(camundaRuntimeClient, coreCaseEventDataService, invalidHearingNoticeService);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldTriggerManualHearingListingTask_whenHearingNoticeWasSkipped() {
        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);
        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);
        when(coreCaseDataService.submitUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);
        when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
            "caseId", CASE_ID,
            "caseEvent", END_BUSINESS_PROCESS,
            "hearingNoticeSkipped", true
        ));

        handler.execute(mockExternalTask, externalTaskService);

        var ordered = inOrder(camundaRuntimeClient, coreCaseDataService, externalTaskService);
        ordered.verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", true);
        ordered.verify(coreCaseDataService).submitUpdate(eq(CASE_ID), any(CaseDataContent.class));
        ordered.verify(coreCaseDataService).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        ordered.verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        ordered.verify(externalTaskService).complete(mockExternalTask, null);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldNotTriggerDuplicateHearingTask_whenSkippedProcessIsAlreadyFinished(boolean pendingFlagAbsent) {
        stubSkippedProcess(BusinessProcessStatus.FINISHED);
        if (!pendingFlagAbsent) {
            when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
                "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS,
                "hearingNoticeSkipped", true, "invalidHearingNoticePending", false));
        }

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).submitUpdate(anyString(), any(CaseDataContent.class));
        verify(coreCaseDataService, never()).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verifyNoInteractions(camundaRuntimeClient, coreCaseEventDataService);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldNotTriggerHearingTask_whenEndingBusinessProcessFails() {
        stubSkippedProcess(BusinessProcessStatus.READY);
        when(coreCaseDataService.submitUpdate(eq(CASE_ID), any(CaseDataContent.class)))
            .thenThrow(new RuntimeException("CCD update failed"));

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verify(externalTaskService, never()).complete(mockExternalTask, null);
        verify(externalTaskService).handleFailure(eq(mockExternalTask), eq("CCD update failed"),
                                                anyString(), anyInt(), anyLong());
    }

    @Test
    void shouldRetryHearingTaskCreation_whenEventFailsAfterBusinessProcessEnds() {
        stubSkippedProcess(BusinessProcessStatus.READY);
        doThrow(new RuntimeException("CCD event failed")).doNothing()
            .when(coreCaseDataService).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);

        handler.execute(mockExternalTask, externalTaskService);

        verify(externalTaskService, never()).complete(mockExternalTask, null);
        verify(externalTaskService).handleFailure(eq(mockExternalTask), eq("CCD event failed"),
                                                anyString(), anyInt(), anyLong());
        verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", true);
        verify(camundaRuntimeClient, never()).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);

        // The successful END_BUSINESS_PROCESS update is persisted before the failed event call.
        stubSkippedProcess(BusinessProcessStatus.FINISHED);
        when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
            "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS,
            "hearingNoticeSkipped", true, "invalidHearingNoticePending", true));
        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, times(1)).submitUpdate(eq(CASE_ID), any(CaseDataContent.class));
        verify(coreCaseDataService, times(2)).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldNotRepeatSuccessfulEvent_whenClearingPendingFlagFails() {
        stubSkippedProcess(BusinessProcessStatus.READY);
        doNothing().when(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", true);
        doThrow(new RuntimeException("Camunda unavailable")).doNothing()
            .when(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        when(coreCaseEventDataService.getEventsForCase(CASE_ID)).thenReturn(List.of())
            .thenReturn(List.of(CaseEventDetail.builder().id(INVALID_HEARING_NOTICE.name())
                                   .description(EVENT_DESCRIPTION).build()));

        handler.execute(mockExternalTask, externalTaskService);

        verify(externalTaskService, never()).complete(mockExternalTask, null);
        verify(externalTaskService).handleFailure(eq(mockExternalTask), eq("Camunda unavailable"),
                                                anyString(), anyInt(), anyLong());
        stubPendingRetry();
        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                                               Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verify(camundaRuntimeClient, times(2)).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldRecoverSuccessfulEvent_whenCcdResponseWasLost() {
        stubPendingRetry();
        when(coreCaseEventDataService.getEventsForCase(CASE_ID)).thenReturn(List.of(
            CaseEventDetail.builder().id(INVALID_HEARING_NOTICE.name()).description(EVENT_DESCRIPTION).build()));

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                                                       Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldCreateTask_whenHistoryContainsOnlyOtherProcessesOrEvents() {
        stubPendingRetry();
        when(coreCaseEventDataService.getEventsForCase(CASE_ID)).thenReturn(List.of(
            CaseEventDetail.builder().id(INVALID_HEARING_NOTICE.name()).description("Other process").build(),
            CaseEventDetail.builder().id(END_BUSINESS_PROCESS.name()).description(EVENT_DESCRIPTION).build(),
            CaseEventDetail.builder().id(INVALID_HEARING_NOTICE.name()).build()));

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                                               Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldNotSubmitEventOrClearPendingFlag_whenHistoryLookupFails() {
        stubPendingRetry();
        when(coreCaseEventDataService.getEventsForCase(CASE_ID))
            .thenThrow(new RuntimeException("History unavailable"));

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).triggerEvent(Long.valueOf(CASE_ID), INVALID_HEARING_NOTICE,
                                                       Map.of(), "Invalid hearing notice", EVENT_DESCRIPTION);
        verifyNoInteractions(camundaRuntimeClient);
        verify(externalTaskService, never()).complete(mockExternalTask, null);
        verify(externalTaskService).handleFailure(eq(mockExternalTask), eq("History unavailable"),
                                                anyString(), anyInt(), anyLong());
    }

    @Test
    void shouldPersistResponseWithEvent_whenResponseIdentityIsAvailable() {
        stubSkippedProcess(BusinessProcessStatus.READY);
        final var response = stubResponseIdentity(false);

        handler.execute(mockExternalTask, externalTaskService);

        var ordered = inOrder(coreCaseDataService, invalidHearingNoticeService, camundaRuntimeClient, externalTaskService);
        ordered.verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", true);
        ordered.verify(coreCaseDataService).submitUpdate(eq(CASE_ID), any(CaseDataContent.class));
        ordered.verify(invalidHearingNoticeService).recordAndTriggerEvent(CASE_ID, response, EVENT_DESCRIPTION);
        ordered.verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        ordered.verify(externalTaskService).complete(mockExternalTask, null);
        verify(coreCaseDataService, never()).triggerEvent(anyLong(), eq(INVALID_HEARING_NOTICE), any(), anyString(), anyString());
    }

    @Test
    void shouldRetryResponsePersistence_withoutClearingPendingOnFailure() {
        stubPendingRetry();
        var response = stubResponseIdentity(true);
        doThrow(new RuntimeException("CCD submission failed")).doNothing()
            .when(invalidHearingNoticeService).recordAndTriggerEvent(CASE_ID, response, EVENT_DESCRIPTION);

        handler.execute(mockExternalTask, externalTaskService);

        verify(camundaRuntimeClient, never()).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        verify(externalTaskService, never()).complete(mockExternalTask, null);

        handler.execute(mockExternalTask, externalTaskService);

        verify(invalidHearingNoticeService, times(2)).recordAndTriggerEvent(CASE_ID, response, EVENT_DESCRIPTION);
        verify(camundaRuntimeClient).setProcessVariable(PROCESS_INSTANCE_ID, "invalidHearingNoticePending", false);
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    private InvalidHearingNoticeProcessed stubResponseIdentity(boolean pending) {
        var response = new InvalidHearingNoticeProcessed("hearing-1", 1L, LocalDateTime.of(2026, 9, 28, 10, 0));
        when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
            "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS, "hearingNoticeSkipped", true,
            "invalidHearingNoticePending", pending, "hearingId", response.getHearingId(),
            "requestVersion", response.getRequestVersion(), "responseDateTime", response.getResponseReceivedDateTime()));
        return response;
    }

    private void stubPendingRetry() {
        stubSkippedProcess(BusinessProcessStatus.FINISHED);
        when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
            "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS,
            "hearingNoticeSkipped", true, "invalidHearingNoticePending", true));
    }

    private void stubSkippedProcess(BusinessProcessStatus status) {
        CaseData caseData = new CaseDataBuilder().atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(status)).build();
        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS))
            .thenReturn(startEventResponse(new CaseDetailsBuilder().data(caseData).build()));
        when(mockExternalTask.getAllVariables()).thenReturn(Map.of(
            "caseId", CASE_ID, "caseEvent", END_BUSINESS_PROCESS, "hearingNoticeSkipped", true));
    }

    @Test
    void shouldBeRetryGuarded() {
        assertThat(handler.isRetryGuarded()).isTrue();
    }

    @Test
    void shouldRetryOnBadGatewayDuringSubmitUpdate() {
        when(mockExternalTask.getRetries()).thenReturn(null);

        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);

        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);

        FeignException badGateway = FeignException.errorStatus(
            "submitUpdate",
            Response.builder()
                .request(Request.create(
                    Request.HttpMethod.POST,
                    "http://core-case-data-api/cases/" + CASE_ID + "/events",
                    Collections.emptyMap(),
                    null,
                    StandardCharsets.UTF_8,
                    null
                ))
                .status(502)
                .reason("Bad Gateway")
                .build()
        );
        when(coreCaseDataService.submitUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenThrow(badGateway);

        handler.execute(mockExternalTask, externalTaskService);

        verify(externalTaskService).handleFailure(
            eq(mockExternalTask),
            anyString(),
            anyString(),
            eq(2),
            anyLong()
        );
        verify(externalTaskService, never()).complete(any(), any());
    }

    @Test
    void shouldNotResetNewBusinessProcess_whenRetriedAfterNewProcessTriggeredBetweenAttempts() {
        when(mockExternalTask.getRetries()).thenReturn(2);

        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess()
                                 .setStatus(BusinessProcessStatus.READY)
                                 .setCamundaEvent("NEW_EVENT"))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);

        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).submitUpdate(anyString(), any(CaseDataContent.class));
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldNotResetDispatchedBusinessProcess_whenRetried() {
        when(mockExternalTask.getRetries()).thenReturn(1);

        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.DISPATCHED))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS))
            .thenReturn(startEventResponse(caseDetails));

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService, never()).submitUpdate(anyString(), any(CaseDataContent.class));
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    @Test
    void shouldResetStartedBusinessProcess_whenRetriedAndFirstAttemptNotApplied() {
        when(mockExternalTask.getRetries()).thenReturn(2);

        CaseData caseData = new CaseDataBuilder()
            .atStateClaimDraft()
            .businessProcess(new BusinessProcess()
                                 .setStatus(BusinessProcessStatus.STARTED)
                                 .setProcessInstanceId("parentProcessInstanceId"))
            .build();

        CaseDetails caseDetails = new CaseDetailsBuilder().data(caseData).build();
        StartEventResponse startEventResponse = startEventResponse(caseDetails);

        when(coreCaseDataService.startUpdate(CASE_ID, END_BUSINESS_PROCESS)).thenReturn(startEventResponse);
        when(coreCaseDataService.submitUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

        handler.execute(mockExternalTask, externalTaskService);

        verify(coreCaseDataService).submitUpdate(CASE_ID, getCaseDataContent(caseDetails, startEventResponse));
        verify(externalTaskService).complete(mockExternalTask, null);
    }

    private StartEventResponse startEventResponse(CaseDetails caseDetails) {
        return StartEventResponse.builder()
            .token("1234")
            .eventId(END_BUSINESS_PROCESS.name())
            .caseDetails(caseDetails)
            .build();
    }

    private CaseDataContent getCaseDataContent(CaseDetails caseDetails, StartEventResponse value) {
        caseDetails.getData().put("businessProcess", new BusinessProcess().setStatus(BusinessProcessStatus.FINISHED));

        return CaseDataContent.builder()
            .eventToken(value.getToken())
            .event(Event.builder()
                       .id(value.getEventId())
                       .build())
            .data(caseDetails.getData())
            .build();
    }
}
