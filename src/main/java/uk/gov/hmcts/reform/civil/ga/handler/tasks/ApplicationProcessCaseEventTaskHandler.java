package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.exceptions.NotRetryableException;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.service.data.ExternalTaskInput;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;

import java.util.Map;
import java.util.Objects;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Slf4j
@Component
public class ApplicationProcessCaseEventTaskHandler extends BaseExternalTaskHandler {

    private final CaseDetailsConverter caseDetailsConverter;
    private final GaStateFlowEngine stateFlowEngine;
    private final GaCoreCaseDataService coreCaseDataService;
    private final ObjectMapper mapper;
    private final CamundaRuntimeClient camundaRuntimeClient;

    public ApplicationProcessCaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        CaseDetailsConverter caseDetailsConverter,
        GaStateFlowEngine stateFlowEngine,
        GaCoreCaseDataService coreCaseDataService,
        ObjectMapper mapper,
        CamundaRuntimeClient camundaRuntimeClient
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.caseDetailsConverter = caseDetailsConverter;
        this.stateFlowEngine = stateFlowEngine;
        this.coreCaseDataService = coreCaseDataService;
        this.mapper = mapper;
        this.camundaRuntimeClient = camundaRuntimeClient;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        log.info("Starting handleTask for ExternalTask ID: {}", externalTask.getId());

        // --- TEST RIG START ---
        if ("GenerateDraftDocumentId".equals(externalTask.getActivityId())) {
            Object alreadyStopped = externalTask.getVariable("TEST_RIG_DRAFT_STOPPED");
            boolean isAlreadyStopped = alreadyStopped instanceof Boolean
                ? (Boolean) alreadyStopped
                : Boolean.parseBoolean(String.valueOf(alreadyStopped));
            if (!isAlreadyStopped) {
                camundaRuntimeClient.setProcessVariable(
                    externalTask.getProcessInstanceId(),
                    "TEST_RIG_DRAFT_STOPPED",
                    true
                );
                log.warn("TEST RIG: Intentionally halting at GenerateDraftDocumentId for processInstanceId: {}",
                         externalTask.getProcessInstanceId());
                throw new NotRetryableException("TEST RIG: Halting at GenerateDraftDocumentId to freeze CCD state.");
            }
        }
        // --- TEST RIG END ---

        ExternalTaskInput variables = mapper.convertValue(externalTask.getAllVariables(), ExternalTaskInput.class);
        String generalApplicationCaseId = variables.getCaseId();
        StartEventResponse startEventResponse = coreCaseDataService.startGaUpdate(generalApplicationCaseId,
            variables.getCaseEvent());
        CaseData startEventData = caseDetailsConverter.toCaseData(startEventResponse.getCaseDetails());
        BusinessProcess businessProcess = startEventData.getBusinessProcess();
        if (isApplicationEventAlreadyProcessed(externalTask, businessProcess)) {
            log.info("GA event {} for caseId {} activityId {} is already processed",
                     variables.getCaseEvent(), generalApplicationCaseId, externalTask.getActivityId());
            return new ExternalTaskData().setParentCaseData(
                caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails()));
        }

        businessProcess.updateActivityId(externalTask.getActivityId());
        businessProcess.updateProcessInstanceId(externalTask.getProcessInstanceId());
        CaseDataContent caseDataContent = caseDataContent(startEventResponse, businessProcess);
        var data = coreCaseDataService.submitGaUpdate(generalApplicationCaseId, caseDataContent);
        log.info("Successfully submitted update for caseId: {}", generalApplicationCaseId);
        return new ExternalTaskData().setParentCaseData(data);
    }

    private boolean isApplicationEventAlreadyProcessed(ExternalTask externalTask, BusinessProcess businessProcess) {
        if (isEventAlreadyProcessed(externalTask, businessProcess)) {
            return true;
        }
        if (businessProcess == null
            || businessProcess.getProcessInstanceId() == null
            || externalTask.getProcessInstanceId() == null
            || externalTask.getActivityId() == null
            || !Objects.equals(externalTask.getActivityId(), businessProcess.getActivityId())) {
            return false;
        }
        // Older GA events retained the ID of the called start subprocess rather than its parent.
        return camundaRuntimeClient.isCompletedChildProcess(
            businessProcess.getProcessInstanceId(), externalTask.getProcessInstanceId(),
            "GA_StartGeneralApplicationBusinessProcess");
    }

    @Override
    public VariableMap getVariableMap(ExternalTaskData externalTaskData) {
        var caseData = externalTaskData.parentCaseData().orElseThrow();
        VariableMap variables = Variables.createVariables();
        var stateFlow = stateFlowEngine.evaluate(caseData);
        variables.putValue(FLOW_STATE, stateFlow.getState().getName());
        variables.putValue(FLOW_FLAGS, stateFlow.getFlags());
        variables.putValue("generalAppParentCaseLink", caseData.getGeneralAppParentCaseLink().getCaseReference());
        return variables;
    }

    private CaseDataContent caseDataContent(StartEventResponse startEventResponse,
                                            BusinessProcess businessProcess) {
        Map<String, Object> updatedData = startEventResponse.getCaseDetails().getData();
        updatedData.put("businessProcess", businessProcess);

        return CaseDataContent.builder()
            .eventToken(startEventResponse.getToken())
            .event(Event.builder().id(startEventResponse.getEventId())
                .summary(null)
                .description(null)
                .build())
            .data(updatedData)
            .build();
    }
}
