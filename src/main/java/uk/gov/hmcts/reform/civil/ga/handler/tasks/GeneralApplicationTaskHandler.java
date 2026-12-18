package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.Event;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.exceptions.NotRetryableException;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.model.GeneralAppParentCaseLink;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;
import uk.gov.hmcts.reform.civil.service.data.ExternalTaskInput;

import java.util.Map;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Component
public class GeneralApplicationTaskHandler extends BaseExternalTaskHandler {

    private final GaCoreCaseDataService coreCaseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final ObjectMapper mapper;
    private final GaStateFlowEngine stateFlowEngine;
    private final CamundaRuntimeClient camundaRuntimeClient;

    public GeneralApplicationTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        GaCoreCaseDataService coreCaseDataService,
        CaseDetailsConverter caseDetailsConverter,
        ObjectMapper mapper,
        GaStateFlowEngine stateFlowEngine,
        CamundaRuntimeClient camundaRuntimeClient
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
        this.caseDetailsConverter = caseDetailsConverter;
        this.mapper = mapper;
        this.stateFlowEngine = stateFlowEngine;
        this.camundaRuntimeClient = camundaRuntimeClient;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        // --- TEST RIG START ---
        if ("DraftDocumentGenerator".equals(externalTask.getActivityId())
            && "GA_INITIATE_PROCESS_ID".equals(externalTask.getProcessDefinitionKey())) {
            Object alreadyStopped = externalTask.getVariable("TEST_RIG_DRAFT_STOPPED");
            if (alreadyStopped == null && externalTask.getAllVariables() != null) {
                alreadyStopped = externalTask.getAllVariables().get("TEST_RIG_DRAFT_STOPPED");
            }
            boolean isAlreadyStopped = alreadyStopped instanceof Boolean
                ? (Boolean) alreadyStopped
                : Boolean.parseBoolean(String.valueOf(alreadyStopped));
            if (!isAlreadyStopped) {
                camundaRuntimeClient.setProcessVariable(
                    externalTask.getProcessInstanceId(),
                    "TEST_RIG_DRAFT_STOPPED",
                    true
                );
                log.warn("TEST RIG: Intentionally halting at DraftDocumentGenerator for processInstanceId: {}",
                         externalTask.getProcessInstanceId());
                throw new NotRetryableException("TEST RIG: Halting at DraftDocumentGenerator to freeze CCD state.");
            }
        }
        // --- TEST RIG END ---

        ExternalTaskInput variables = mapper.convertValue(externalTask.getAllVariables(), ExternalTaskInput.class);
        String generalApplicationCaseId = variables.getGeneralApplicationCaseId();
        if (StringUtils.isBlank(generalApplicationCaseId)) {
            if ("GA_INITIATE_PROCESS_ID".equals(externalTask.getProcessDefinitionKey())) {
                throw new NotRetryableException("generalApplicationCaseId missing for parent case "
                    + variables.getCaseId() + ", process instance " + externalTask.getProcessInstanceId());
            }
            // Other GA workflows use caseId for the GA case itself.
            generalApplicationCaseId = variables.getCaseId();
        }
        StartEventResponse startEventResponse = coreCaseDataService.startGaUpdate(generalApplicationCaseId,
                                                                                variables.getCaseEvent());
        log.info("Started GA update event for case ID: {} with event: {}", externalTask.getId(), variables.getCaseEvent());
        GeneralApplicationCaseData startEventData = caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails());
        BusinessProcess businessProcess = startEventData
            .getBusinessProcess().copy()
            .setActivityId(externalTask.getActivityId());
        CaseDataContent caseDataContent = caseDataContent(startEventResponse, businessProcess,
                                                          variables, startEventData.getGeneralAppParentCaseLink());

        var caseData = coreCaseDataService.submitGaUpdate(generalApplicationCaseId, caseDataContent);

        return new ExternalTaskData().setParentCaseData(caseData);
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

    @Override
    public int getMaxAttempts() {
        return 1;
    }

    private CaseDataContent caseDataContent(StartEventResponse startEventResponse,
                                            BusinessProcess businessProcess, ExternalTaskInput variables,
                                            GeneralAppParentCaseLink generalAppParentCaseLink) {
        Map<String, Object> updatedData = startEventResponse.getCaseDetails().getData();
        updatedData.put("businessProcess", businessProcess);

        if (generalAppParentCaseLink == null
            || StringUtils.isBlank(generalAppParentCaseLink.getCaseReference())) {
            updatedData.put("generalAppParentCaseLink", new GeneralAppParentCaseLink()
                .setCaseReference(variables.getCaseId()));
        }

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
