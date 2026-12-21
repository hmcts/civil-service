package uk.gov.hmcts.reform.civil.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseEventDetail;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.TRIGGER_MAIN_CASE_FROM_GA;

@ExtendWith(MockitoExtension.class)
class VaryJudgmentTaskServiceTest {

    private static final String PARENT_ID = "1234567890123456";
    private static final String APPLICATION_ID = "9876543210123456";
    private static final String SUMMARY = "Application to Vary Judgment";
    private static final String DESCRIPTION = "Application to vary judgment " + APPLICATION_ID;

    @Mock
    private CoreCaseDataService coreCaseDataService;
    @Mock
    private CoreCaseEventDataService eventDataService;
    @InjectMocks
    private VaryJudgmentTaskService service;

    @Test
    void shouldSubmitWhenHistoryIsEmpty() {
        when(eventDataService.getEventsForCase(PARENT_ID)).thenReturn(List.of());

        service.triggerForApplication(PARENT_ID, APPLICATION_ID);

        verifySubmission();
    }

    @Test
    void shouldSkipRedeliveryAfterCommit() {
        givenEvent(TRIGGER_MAIN_CASE_FROM_GA.name(), DESCRIPTION);

        service.triggerForApplication(PARENT_ID, APPLICATION_ID);

        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldSubmitForDifferentApplicationOnSameClaim() {
        givenEvent(TRIGGER_MAIN_CASE_FROM_GA.name(), "Application to vary judgment 1111111111111111");

        service.triggerForApplication(PARENT_ID, APPLICATION_ID);

        verifySubmission();
    }

    @Test
    void shouldIgnoreDifferentEventWithSameDescription() {
        givenEvent("OTHER", DESCRIPTION);

        service.triggerForApplication(PARENT_ID, APPLICATION_ID);

        verifySubmission();
    }

    @Test
    void shouldIgnoreEventWithoutDescription() {
        givenEvent(TRIGGER_MAIN_CASE_FROM_GA.name(), null);

        service.triggerForApplication(PARENT_ID, APPLICATION_ID);

        verifySubmission();
    }

    @Test
    void shouldPropagateHistoryFailureWithoutSubmitting() {
        IllegalStateException failure = new IllegalStateException("History unavailable");
        when(eventDataService.getEventsForCase(PARENT_ID)).thenThrow(failure);

        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> service.triggerForApplication(PARENT_ID, APPLICATION_ID)));
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldPropagateSubmissionFailure() {
        when(eventDataService.getEventsForCase(PARENT_ID)).thenReturn(List.of());
        IllegalStateException failure = new IllegalStateException("Submission failed");
        doThrow(failure).when(coreCaseDataService).triggerEvent(
            Long.valueOf(PARENT_ID), TRIGGER_MAIN_CASE_FROM_GA, Map.of(), SUMMARY, DESCRIPTION
        );

        assertSame(failure, assertThrows(IllegalStateException.class,
            () -> service.triggerForApplication(PARENT_ID, APPLICATION_ID)));
    }

    private void givenEvent(String id, String description) {
        CaseEventDetail event = CaseEventDetail.builder().id(id).description(description).build();
        when(eventDataService.getEventsForCase(PARENT_ID)).thenReturn(List.of(event));
    }

    private void verifySubmission() {
        verify(coreCaseDataService).triggerEvent(
            Long.valueOf(PARENT_ID), TRIGGER_MAIN_CASE_FROM_GA, Map.of(), SUMMARY, DESCRIPTION
        );
    }
}
