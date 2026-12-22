package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;
import uk.gov.hmcts.reform.civil.ga.stateflow.GaStateFlow;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.sampledata.CaseDetailsBuilder;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;
import uk.gov.hmcts.reform.civil.stateflow.model.State;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.INITIATE_GENERAL_APPLICATION;
import static uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler.FLOW_FLAGS;

@ExtendWith(MockitoExtension.class)
class GaSpecExternalCaseEventTaskHandlerTest {

    private static final String CASE_ID = "1";

    @Mock
    private ExternalTask mockTask;

    @Mock
    private ExternalTaskService externalTaskService;

    @Mock
    private GaCoreCaseDataService coreCaseDataService;

    @Mock
    private CaseDetailsConverter caseDetailsConverter;

    @Mock
    private GaStateFlowEngine gaStateFlowEngine;

    private GaSpecExternalCaseEventTaskHandler gaSpecCaseEventTaskHandler;

    @Spy
    private ObjectMapper objectMapper = ObjectMapperFactory.instance();

    @BeforeEach
    void setUp() {
        EventProperties eventProperties = new EventProperties();
        eventProperties.setRetryCount(3);
        gaSpecCaseEventTaskHandler = new GaSpecExternalCaseEventTaskHandler(
            new ExternalTaskCompletionService(),
            eventProperties,
            coreCaseDataService,
            caseDetailsConverter,
            objectMapper,
            gaStateFlowEngine
        );
    }

    @Nested
    class NotifyRespondent {

        @BeforeEach
        void setup() {
            when(mockTask.getTopicName()).thenReturn("test");

            GaStateFlow stateFlow = mock(GaStateFlow.class);
            State state = mock(State.class);
            when(state.getName()).thenReturn("MAIN.DRAFT");
            when(stateFlow.getState()).thenReturn(state);
            when(stateFlow.getFlags()).thenReturn(Map.of());
            when(gaStateFlowEngine.evaluate(any(GeneralApplicationCaseData.class))).thenReturn(stateFlow);

            Map<String, Object> variables = Map.of(
                "caseId", CASE_ID,
                "caseEvent", INITIATE_GENERAL_APPLICATION.name()
            );

            when(mockTask.getAllVariables()).thenReturn(variables);
        }

        @Test
        void shouldTriggerCCDEvent_whenHandlerIsExecuted() {
            BusinessProcess businessProcess = new BusinessProcess()
                .setStatus(BusinessProcessStatus.READY)
                .setProcessInstanceId("other-id");
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(businessProcess)
                .build();
            VariableMap variables = Variables.createVariables();
            variables.putValue(BaseExternalTaskHandler.FLOW_STATE, "MAIN.DRAFT");
            variables.putValue(FLOW_FLAGS, Map.of());

            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();

            when(mockTask.getProcessInstanceId()).thenReturn("process-id");
            when(caseDetailsConverter.toGeneralApplicationCaseData(any(CaseDetails.class))).thenReturn(caseData);
            when(coreCaseDataService.startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());
            when(coreCaseDataService.submitGaUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

            gaSpecCaseEventTaskHandler.execute(mockTask, externalTaskService);

            verify(coreCaseDataService).startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION);
            verify(coreCaseDataService).submitGaUpdate(eq(CASE_ID), any(CaseDataContent.class));
            verify(externalTaskService).complete(mockTask, variables);
        }

        @Test
        void shouldStampProcessInstanceIdAndActivityId_whenNoProcessInstanceIdWasStoredPreviously() {
            BusinessProcess businessProcess = new BusinessProcess()
                .setStatus(BusinessProcessStatus.READY);
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(businessProcess)
                .build();
            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();

            when(mockTask.getProcessInstanceId()).thenReturn("process-id");
            when(mockTask.getActivityId()).thenReturn("activity-id");
            when(caseDetailsConverter.toGeneralApplicationCaseData(any(CaseDetails.class))).thenReturn(caseData);
            when(coreCaseDataService.startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());
            when(coreCaseDataService.submitGaUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

            gaSpecCaseEventTaskHandler.execute(mockTask, externalTaskService);

            ArgumentCaptor<CaseDataContent> contentCaptor = ArgumentCaptor.forClass(CaseDataContent.class);
            verify(coreCaseDataService).submitGaUpdate(eq(CASE_ID), contentCaptor.capture());
            BusinessProcess submitted = (BusinessProcess) ((Map<?, ?>) contentCaptor.getValue().getData())
                .get("businessProcess");
            assertThat(submitted.getProcessInstanceId()).isEqualTo("process-id");
            assertThat(submitted.getActivityId()).isEqualTo("activity-id");
            assertThat(businessProcess.getProcessInstanceId()).isNull();
        }

        @Test
        void shouldReplaceDifferentProcessInstanceId_whenSubmitting() {
            BusinessProcess businessProcess = new BusinessProcess()
                .setStatus(BusinessProcessStatus.READY)
                .setProcessInstanceId("other-id")
                .setActivityId("other-activity");
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(businessProcess)
                .build();
            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();

            when(mockTask.getProcessInstanceId()).thenReturn("process-id");
            when(mockTask.getActivityId()).thenReturn("activity-id");
            when(caseDetailsConverter.toGeneralApplicationCaseData(any(CaseDetails.class))).thenReturn(caseData);
            when(coreCaseDataService.startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());
            when(coreCaseDataService.submitGaUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

            gaSpecCaseEventTaskHandler.execute(mockTask, externalTaskService);

            ArgumentCaptor<CaseDataContent> contentCaptor = ArgumentCaptor.forClass(CaseDataContent.class);
            verify(coreCaseDataService).submitGaUpdate(eq(CASE_ID), contentCaptor.capture());
            BusinessProcess submitted = (BusinessProcess) ((Map<?, ?>) contentCaptor.getValue().getData())
                .get("businessProcess");
            assertThat(submitted.getProcessInstanceId()).isEqualTo("process-id");
            assertThat(submitted.getActivityId()).isEqualTo("activity-id");
        }

        @Test
        void shouldNotReplaceProcessInstanceIdOfAnotherStartedProcess_whenSubmitting() {
            BusinessProcess businessProcess = new BusinessProcess()
                .setStatus(BusinessProcessStatus.STARTED)
                .setProcessInstanceId("claim-process-id")
                .setActivityId("claim-activity");
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(businessProcess)
                .build();
            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();

            when(mockTask.getProcessInstanceId()).thenReturn("process-id");
            when(mockTask.getActivityId()).thenReturn("activity-id");
            when(caseDetailsConverter.toGeneralApplicationCaseData(any(CaseDetails.class))).thenReturn(caseData);
            when(coreCaseDataService.startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());
            when(coreCaseDataService.submitGaUpdate(eq(CASE_ID), any(CaseDataContent.class))).thenReturn(caseData);

            gaSpecCaseEventTaskHandler.execute(mockTask, externalTaskService);

            ArgumentCaptor<CaseDataContent> contentCaptor = ArgumentCaptor.forClass(CaseDataContent.class);
            verify(coreCaseDataService).submitGaUpdate(eq(CASE_ID), contentCaptor.capture());
            BusinessProcess submitted = (BusinessProcess) ((Map<?, ?>) contentCaptor.getValue().getData())
                .get("businessProcess");
            assertThat(submitted.getProcessInstanceId()).isEqualTo("claim-process-id");
            assertThat(submitted.getStatus()).isEqualTo(BusinessProcessStatus.STARTED);
            assertThat(submitted.getActivityId()).isEqualTo("activity-id");
        }

        @Test
        void shouldNotTriggerCCDEvent_whenEventIsAlreadyProcessed() {
            String processInstanceId = "process-id";
            String activityId = "activity-id";
            BusinessProcess businessProcess = new BusinessProcess()
                .setStatus(BusinessProcessStatus.STARTED)
                .setProcessInstanceId(processInstanceId)
                .setActivityId(activityId);
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(businessProcess)
                .build();
            VariableMap variables = Variables.createVariables();
            variables.putValue(BaseExternalTaskHandler.FLOW_STATE, "MAIN.DRAFT");
            variables.putValue(FLOW_FLAGS, Map.of());

            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();

            when(mockTask.getProcessInstanceId()).thenReturn(processInstanceId);
            when(mockTask.getActivityId()).thenReturn(activityId);
            when(caseDetailsConverter.toGeneralApplicationCaseData(any(CaseDetails.class))).thenReturn(caseData);
            when(coreCaseDataService.startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());

            gaSpecCaseEventTaskHandler.execute(mockTask, externalTaskService);

            verify(coreCaseDataService).startGaUpdate(CASE_ID, INITIATE_GENERAL_APPLICATION);
            verify(coreCaseDataService, never()).submitGaUpdate(any(), any());
            verify(externalTaskService).complete(mockTask, variables);
        }
    }

    @Test
    void shouldBeRetryGuarded() {
        assertThat(gaSpecCaseEventTaskHandler.isRetryGuarded()).isTrue();
    }
}
