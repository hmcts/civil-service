package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.ga.handler.GeneralApplicationBaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.GeneralAppParentCaseLink;
import uk.gov.hmcts.reform.civil.sampledata.CaseDetailsBuilder;
import uk.gov.hmcts.reform.civil.ga.stateflow.GaStateFlow;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;
import uk.gov.hmcts.reform.civil.stateflow.model.State;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;

import java.util.Map;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE;
import static uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler.FLOW_FLAGS;
import static uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler.FLOW_STATE;

@ExtendWith(MockitoExtension.class)
public class GeneralApplicationTaskHandlerTest extends GeneralApplicationBaseCallbackHandlerTest {

    private static final String GA_CASE_ID = "1";

    @Mock
    private ExternalTask mockTask;

    @Mock
    private ExternalTaskService externalTaskService;

    @Mock
    private CaseDetailsConverter caseDetailsConverter;

    @Mock
    private GaCoreCaseDataService coreCaseDataService;

    @Mock
    private GaStateFlowEngine stateFlowEngine;

    @Mock
    private CamundaRuntimeClient camundaRuntimeClient;

    @Mock
    private GaStateFlow mockedStateFlow;

    private GeneralApplicationTaskHandler generalApplicationTaskHandler;

    @Spy
    private ObjectMapper objectMapper = ObjectMapperFactory.instance();

    private final CaseDataContent caseDataContent = CaseDataContent.builder().build();

    @BeforeEach
    void init() {
        EventProperties eventProperties = new EventProperties();
        eventProperties.setRetryCount(3);
        generalApplicationTaskHandler = new GeneralApplicationTaskHandler(
            new ExternalTaskCompletionService(),
            eventProperties,
            coreCaseDataService,
            caseDetailsConverter,
            objectMapper,
            stateFlowEngine,
            camundaRuntimeClient
        );
        lenient().when(mockTask.getTopicName()).thenReturn("test");
        lenient().when(mockTask.getActivityId()).thenReturn("activityId");
        lenient().when(mockedStateFlow.getState()).thenReturn(State.from("PENDING"));
        lenient().when(stateFlowEngine.evaluate(any(GeneralApplicationCaseData.class))).thenReturn(mockedStateFlow);
    }

    @Nested
    class GeneralApplicationTask {

        @BeforeEach
        void init() {
            Map<String, Object> variables = Map.of(
                "generalApplicationCaseId", GA_CASE_ID,
                "caseEvent", LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE.name()
            );

            when(mockTask.getAllVariables()).thenReturn(variables);
        }

        @Test
        void shouldLinkGAParentCaseLinkWhenParentCaseReferenceIsNull() {
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
                .build();

            VariableMap variables = Variables.createVariables();
            variables.putValue(FLOW_STATE, "MAIN.DRAFT");
            variables.putValue(FLOW_FLAGS, Map.of());

            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();
            StartEventResponse startEventResponse = StartEventResponse.builder().caseDetails(caseDetails).build();

            when(caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails()))
                .thenReturn(caseData);

            when(coreCaseDataService.startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());

            when(coreCaseDataService.submitGaUpdate(any(String.class), any(CaseDataContent.class)))
                .thenReturn(caseData);

            coreCaseDataService.submitGaUpdate(GA_CASE_ID, caseDataContent);

            generalApplicationTaskHandler.execute(mockTask, externalTaskService);

            verify(coreCaseDataService).startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE);

            verify(caseDetailsConverter).toGeneralApplicationCaseData(startEventResponse.getCaseDetails());

            verify(coreCaseDataService).submitGaUpdate(GA_CASE_ID, caseDataContent);
        }

        @ParameterizedTest
        @ValueSource(strings = {"GA_EndBusinessProcess", "GA_EndJudgeMakesDecisionBusinessProcess",
            "UPLOAD_TRANSLATED_FREE_GA_SUMMARY_DOC"})
        void shouldUseGaCaseIdForWorkflowsStartedOnGaCase(String processDefinitionKey) {
            when(mockTask.getProcessDefinitionKey()).thenReturn(processDefinitionKey);
            when(mockTask.getAllVariables()).thenReturn(Map.of(
                "caseId", GA_CASE_ID, "caseEvent", LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE.name()));

            shouldLinkGAParentCaseLinkWhenParentCaseReferenceIsNull();
        }

        @Test
        void shouldLinkGAParentCaseLinkWhenParentCaseReferenceIsEmpty() {
            GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
                .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
                .generalAppParentCaseLink(new GeneralAppParentCaseLink())
                .build();

            VariableMap variables = Variables.createVariables();
            variables.putValue(FLOW_STATE, "MAIN.DRAFT");
            variables.putValue(FLOW_FLAGS, Map.of());

            CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();
            StartEventResponse startEventResponse = StartEventResponse.builder().caseDetails(caseDetails).build();

            when(caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails()))
                .thenReturn(caseData);

            when(coreCaseDataService.startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE))
                .thenReturn(StartEventResponse.builder().caseDetails(caseDetails).build());

            when(coreCaseDataService.submitGaUpdate(any(String.class), any(CaseDataContent.class)))
                .thenReturn(caseData);

            coreCaseDataService.submitGaUpdate(GA_CASE_ID, caseDataContent);

            generalApplicationTaskHandler.execute(mockTask, externalTaskService);

            verify(coreCaseDataService).startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE);

            verify(caseDetailsConverter).toGeneralApplicationCaseData(startEventResponse.getCaseDetails());

            verify(coreCaseDataService).submitGaUpdate(GA_CASE_ID, caseDataContent);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void shouldFailWithoutCallingCcdWhenGaIdMissingDuringInitiation(String gaId) {
        when(mockTask.getProcessDefinitionKey()).thenReturn("GA_INITIATE_PROCESS_ID");
        when(mockTask.getProcessInstanceId()).thenReturn("process-123");
        Map<String, Object> variables = new HashMap<>();
        variables.put("caseId", "parent-123");
        variables.put("caseEvent", LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE.name());
        variables.put("generalApplicationCaseId", gaId);
        when(mockTask.getAllVariables()).thenReturn(variables);

        generalApplicationTaskHandler.execute(mockTask, externalTaskService);

        verifyNoInteractions(coreCaseDataService);
        verify(externalTaskService).handleFailure(eq(mockTask),
            eq("generalApplicationCaseId missing for parent case parent-123, process instance process-123"),
            anyString(), eq(0), eq(1000L));
    }

    @Test
    void shouldOnlyAttemptOnce() {
        assertEquals(1, generalApplicationTaskHandler.getMaxAttempts());
    }

    @Test
    void shouldHaltWithNotRetryableException_whenDraftDocumentGeneratorInGaInitiateProcessAndNotAlreadyStopped() {
        when(mockTask.getActivityId()).thenReturn("DraftDocumentGenerator");
        when(mockTask.getProcessDefinitionKey()).thenReturn("GA_INITIATE_PROCESS_ID");
        when(mockTask.getProcessInstanceId()).thenReturn("process-1");
        when(mockTask.getVariable("TEST_RIG_DRAFT_STOPPED")).thenReturn(null);

        generalApplicationTaskHandler.execute(mockTask, externalTaskService);

        verify(camundaRuntimeClient).setProcessVariable("process-1", "TEST_RIG_DRAFT_STOPPED", true);
        verify(externalTaskService).handleFailure(
            eq(mockTask),
            eq("TEST RIG: Halting at DraftDocumentGenerator to freeze CCD state."),
            anyString(),
            eq(0),
            anyLong()
        );
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldProceedNormally_whenDraftDocumentGeneratorInGaInitiateProcessAndAlreadyStopped() {
        when(mockTask.getActivityId()).thenReturn("DraftDocumentGenerator");
        when(mockTask.getProcessDefinitionKey()).thenReturn("GA_INITIATE_PROCESS_ID");
        when(mockTask.getVariable("TEST_RIG_DRAFT_STOPPED")).thenReturn(true);
        when(mockTask.getAllVariables()).thenReturn(Map.of(
            "generalApplicationCaseId", GA_CASE_ID,
            "caseEvent", LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE.name()
        ));

        GeneralApplicationCaseData caseData = new GeneralApplicationCaseDataBuilder().atStateClaimDraft()
            .businessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.READY))
            .build();
        CaseDetails caseDetails = CaseDetailsBuilder.builder().data(caseData).build();
        StartEventResponse startEventResponse = StartEventResponse.builder().caseDetails(caseDetails).build();

        when(caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails()))
            .thenReturn(caseData);
        when(coreCaseDataService.startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE))
            .thenReturn(startEventResponse);
        when(coreCaseDataService.submitGaUpdate(any(String.class), any(CaseDataContent.class)))
            .thenReturn(caseData);

        generalApplicationTaskHandler.execute(mockTask, externalTaskService);

        verify(camundaRuntimeClient, never()).setProcessVariable(any(), any(), any());
        verify(coreCaseDataService).startGaUpdate(GA_CASE_ID, LINK_GENERAL_APPLICATION_CASE_TO_PARENT_CASE);
        verify(coreCaseDataService).submitGaUpdate(eq(GA_CASE_ID), any(CaseDataContent.class));
        verify(externalTaskService).complete(eq(mockTask), any(VariableMap.class));
    }
}
