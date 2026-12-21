package uk.gov.hmcts.reform.civil.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class VaryJudgmentTaskService {

    private final CoreCaseDataService coreCaseDataService;
    private final CoreCaseEventDataService eventDataService;

    public void triggerForApplication(String parentCaseId, String applicationId) {
        // Keep the application reference in the same CCD event so a redelivery can recognise it.
        String description = "Application to vary judgment " + applicationId;
        boolean submitted = eventDataService.getEventsForCase(parentCaseId).stream()
            .anyMatch(event -> CaseEvent.TRIGGER_MAIN_CASE_FROM_GA.name().equals(event.getId())
                && description.equals(event.getDescription()));
        if (!submitted) {
            coreCaseDataService.triggerEvent(Long.valueOf(parentCaseId), CaseEvent.TRIGGER_MAIN_CASE_FROM_GA,
                                             Map.of(), "Application to Vary Judgment", description);
        }
    }
}
