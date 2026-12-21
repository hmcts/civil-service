package uk.gov.hmcts.reform.civil.handler.tasks;

import org.camunda.bpm.client.task.ExternalTask;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;
import uk.gov.hmcts.reform.civil.service.VaryJudgmentTaskService;

import java.util.Objects;

@Component
public class ProcessGaCaseEventTaskHandler extends BaseExternalTaskHandler {

    private final VaryJudgmentTaskService varyJudgmentTaskService;

    public ProcessGaCaseEventTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        VaryJudgmentTaskService varyJudgmentTaskService,
        EventProperties eventProperties
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.varyJudgmentTaskService = varyJudgmentTaskService;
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

        varyJudgmentTaskService.triggerForApplication(parentCaseId, applicationId);
        return new ExternalTaskData();
    }
}
