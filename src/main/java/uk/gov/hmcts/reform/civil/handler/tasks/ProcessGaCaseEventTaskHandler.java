package uk.gov.hmcts.reform.civil.handler.tasks;

import org.camunda.bpm.client.task.ExternalTask;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Component
public class ProcessGaCaseEventTaskHandler extends BaseExternalTaskHandler {

    private final CoreCaseDataService coreCaseDataService;

    public ProcessGaCaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        CoreCaseDataService coreCaseDataService,
        EventProperties eventProperties
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        String parentCaseId = externalTask.getVariable("generalAppParentCaseLink");
        if (parentCaseId == null || parentCaseId.isBlank()) {
            throw new InvalidCaseDataException("Missing generalAppParentCaseLink");
        }
        if (!CaseEvent.TRIGGER_MAIN_CASE_FROM_GA.name().equals(externalTask.getVariable("caseEvent"))) {
            throw new InvalidCaseDataException("Expected TRIGGER_MAIN_CASE_FROM_GA");
        }
        coreCaseDataService.triggerEvent(Long.valueOf(parentCaseId), CaseEvent.TRIGGER_MAIN_CASE_FROM_GA);
        return new ExternalTaskData();
    }
}
