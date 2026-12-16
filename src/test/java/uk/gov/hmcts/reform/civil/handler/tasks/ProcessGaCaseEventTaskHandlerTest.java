package uk.gov.hmcts.reform.civil.handler.tasks;

import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.reform.ccd.client.model.CaseEventDetail;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.CoreCaseEventDataService;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
public class ProcessGaCaseEventTaskHandlerTest {

    @Mock
    private ExternalTask mockTask;

    @Mock
    private ExternalTaskService externalTaskService;

    @Spy
    private EventProperties eventProperties = configuredEventProperties();

    @Spy
    private ExternalTaskCompletionService externalTaskCompletionService = new ExternalTaskCompletionService();

    @Mock
    private CoreCaseDataService coreCaseDataService;

    @Mock
    private CoreCaseEventDataService eventDataService;

    @InjectMocks
    private ProcessGaCaseEventTaskHandler handler;

    @BeforeEach
    void init() {
        when(mockTask.getTopicName()).thenReturn("test");
        when(mockTask.getWorkerId()).thenReturn("worker");
    }

    @Test
    void shouldSubmitOnlyOnceWhenTaskIsRedeliveredAfterCcdCommit() {
        givenVaryApplication();
        CaseEventDetail committed = CaseEventDetail.builder().id("TRIGGER_MAIN_CASE_FROM_GA")
            .description("Application to vary judgment 9876543210123456").build();
        when(eventDataService.getEventsForCase("1234567890123456"))
            .thenReturn(List.of()).thenReturn(List.of(committed));

        assertTrue(handler.isRetryGuarded());
        handler.handleTask(mockTask);
        handler.execute(mockTask, externalTaskService);

        verify(eventDataService, times(2)).getEventsForCase("1234567890123456");
        verify(coreCaseDataService).triggerEvent(1234567890123456L, CaseEvent.TRIGGER_MAIN_CASE_FROM_GA,
                                                 Map.of(), "Application to Vary Judgment",
                                                 "Application to vary judgment 9876543210123456");
        verify(externalTaskService).complete(mockTask, null);
    }

    @Test
    void shouldAllowDifferentApplicationsOnTheSameClaim() {
        givenVaryApplication();
        when(eventDataService.getEventsForCase("1234567890123456")).thenReturn(List.of(
            CaseEventDetail.builder().id("TRIGGER_MAIN_CASE_FROM_GA")
                .description("Application to vary judgment 1111111111111111").build(),
            CaseEventDetail.builder().id("OTHER").description("Application to vary judgment 9876543210123456").build()
        ));

        handler.handleTask(mockTask);

        verify(coreCaseDataService).triggerEvent(1234567890123456L, CaseEvent.TRIGGER_MAIN_CASE_FROM_GA,
                                                 Map.of(), "Application to Vary Judgment",
                                                 "Application to vary judgment 9876543210123456");
    }

    @Test
    void shouldNotSubmitIfHistoryIsUnavailable() {
        givenVaryApplication();
        when(eventDataService.getEventsForCase("1234567890123456")).thenThrow(new IllegalStateException());

        assertThrows(IllegalStateException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldRejectMissingApplicationId() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("TRIGGER_MAIN_CASE_FROM_GA");

        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(coreCaseDataService, eventDataService);
    }

    private void givenVaryApplication() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("TRIGGER_MAIN_CASE_FROM_GA");
        when(mockTask.getVariable("caseId")).thenReturn(9876543210123456L);
    }

    @Test
    void shouldRejectMissingParentLink() {
        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(coreCaseDataService);
    }

    @Test
    void shouldRejectUnexpectedEvent() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("OTHER");
        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(coreCaseDataService);
    }

    private static EventProperties configuredEventProperties() {
        EventProperties properties = new EventProperties();
        properties.setRetryCount(3);
        return properties;
    }

}
