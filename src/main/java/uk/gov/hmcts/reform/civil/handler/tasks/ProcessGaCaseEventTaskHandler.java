package uk.gov.hmcts.reform.civil.handler.tasks;

import org.camunda.bpm.client.task.ExternalTask;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.CoreCaseEventDataService;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

import java.util.Map;
import java.util.Objects;

@Component
public class ProcessGaCaseEventTaskHandler extends BaseExternalTaskHandler {

    private final CoreCaseDataService coreCaseDataService;
    private final CoreCaseEventDataService eventDataService;

    public ProcessGaCaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        CoreCaseDataService coreCaseDataService,
        CoreCaseEventDataService eventDataService,
        EventProperties eventProperties
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
        this.eventDataService = eventDataService;
    }

    @Override
    protected boolean isRetryGuarded() {
        return true;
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
        String applicationId = Objects.toString(externalTask.getVariable("caseId"), "");
        if (applicationId.isBlank()) {
            throw new InvalidCaseDataException("Missing general application caseId");
        }

        // A worker can lose its lock after CCD commits but before Camunda acknowledges completion.
        // Keep the application reference in the same CCD event so a redelivery can recognise it.
        String description = "Application to vary judgment " + applicationId;
        boolean submitted = eventDataService.getEventsForCase(parentCaseId).stream()
            .anyMatch(event -> CaseEvent.TRIGGER_MAIN_CASE_FROM_GA.name().equals(event.getId())
                && description.equals(event.getDescription()));
        if (!submitted) {
            coreCaseDataService.triggerEvent(Long.valueOf(parentCaseId), CaseEvent.TRIGGER_MAIN_CASE_FROM_GA,
                                             Map.of(), "Application to Vary Judgment", description);
        }
        return new ExternalTaskData();
    }
}
