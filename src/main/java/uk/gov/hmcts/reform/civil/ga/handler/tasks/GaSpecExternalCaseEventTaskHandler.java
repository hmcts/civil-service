package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.service.data.ExternalTaskInput;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;

import java.util.Map;

import static java.util.Optional.ofNullable;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Component
public class GaSpecExternalCaseEventTaskHandler extends BaseExternalTaskHandler {

    private final GaCoreCaseDataService coreCaseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final ObjectMapper mapper;
    private final GaStateFlowEngine stateFlowEngine;

    public GaSpecExternalCaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        GaCoreCaseDataService coreCaseDataService,
        CaseDetailsConverter caseDetailsConverter,
        ObjectMapper mapper,
        GaStateFlowEngine stateFlowEngine
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
        this.caseDetailsConverter = caseDetailsConverter;
        this.mapper = mapper;
        this.stateFlowEngine = stateFlowEngine;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {

        ExternalTaskInput variables = mapper.convertValue(externalTask.getAllVariables(), ExternalTaskInput.class);
        String caseId = ofNullable(variables.getCaseId())
            .orElseThrow(() -> new InvalidCaseDataException("The caseId was not provided"));
        CaseEvent caseEvent = ofNullable(variables.getCaseEvent())
            .orElseThrow(() -> new InvalidCaseDataException("The caseEvent was not provided"));
        log.info("Start GA Event {} for caseId {} activityId {}", caseEvent, caseId, externalTask.getActivityId());

        GeneralApplicationCaseData caseData = processCaseEvent(externalTask, caseId, caseEvent);

        return new ExternalTaskData().setParentCaseData(caseData);
    }

    private GeneralApplicationCaseData processCaseEvent(ExternalTask externalTask, String caseId, CaseEvent caseEvent) {
        StartEventResponse startEventResponse = coreCaseDataService.startGaUpdate(caseId, caseEvent);

        GeneralApplicationCaseData startEventData = caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails());
        BusinessProcess businessProcess = startEventData.getBusinessProcess().copy();

        if (isEventAlreadyProcessed(externalTask, businessProcess)) {
            log.info("GA Event {} for caseId {} activityId {} is already processed",
                     startEventResponse.getEventId(),
                     caseId,
                     externalTask.getActivityId());
            return startEventData;
        }

        businessProcess.updateActivityId(externalTask.getActivityId());
        if (shouldStampProcessInstanceId(externalTask, businessProcess)) {
            businessProcess.updateProcessInstanceId(externalTask.getProcessInstanceId());
        }
        CaseDataContent caseDataContent = gaCaseDataContent(startEventResponse, businessProcess);
        return coreCaseDataService.submitGaUpdate(caseId, caseDataContent);
    }

    /**
     * The case updated here is often the parent claim, whose {@code businessProcess} may belong to
     * a claim process that is still running. Its {@code processInstanceId} is used by that process
     * (process variables, stuck-case lookups), so it is only replaced when no process is STARTED
     * on the case, or when it already holds this task's id.
     */
    private static boolean shouldStampProcessInstanceId(ExternalTask externalTask, BusinessProcess businessProcess) {
        return !businessProcess.hasSameProcessInstanceId(externalTask.getProcessInstanceId())
            && businessProcess.getStatusOrDefault() != BusinessProcessStatus.STARTED;
    }

    @Override
    public VariableMap getVariableMap(ExternalTaskData externalTaskData) {
        var data = externalTaskData.parentCaseData().orElseThrow();
        VariableMap variables = Variables.createVariables();
        var stateFlow = stateFlowEngine.evaluate(data);
        variables.putValue(FLOW_STATE, stateFlow.getState().getName());
        variables.putValue(FLOW_FLAGS, stateFlow.getFlags());
        return variables;
    }

    private CaseDataContent gaCaseDataContent(StartEventResponse startGaEventResponse,
                                              BusinessProcess businessProcess) {
        Map<String, Object> objectDataMap = startGaEventResponse.getCaseDetails().getData();
        objectDataMap.put("businessProcess", businessProcess);

        return CaseDataContent.builder()
                .eventToken(startGaEventResponse.getToken())
                .event(Event.builder().id(startGaEventResponse.getEventId())
                        .build())
                .data(objectDataMap)
                .build();
    }

    /**
     * Guarded by {@code isEventAlreadyProcessed} in {@code processCaseEvent}. This handler writes
     * {@code activityId} on every submit and {@code processInstanceId} unless another process is
     * STARTED on the case, so the guard matches on a re-run after a 502/503/504 even in processes
     * that never run {@code GaStartGeneralApplicationBusinessProcessTaskHandler} (for example the GA
     * initiate process). When another process is STARTED on the case its id is left alone and the
     * guard cannot match, so a re-run submits the event again, as it did before this guard existed.
     */
    @Override
    protected boolean isRetryGuarded() {
        return true;
    }
}
