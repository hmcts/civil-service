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
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @InjectMocks
    private ProcessGaCaseEventTaskHandler handler;

    @BeforeEach
    void init() {
        when(mockTask.getTopicName()).thenReturn("test");
        when(mockTask.getWorkerId()).thenReturn("worker");
    }

    @Test
    void shouldEmitProcessGaCaseEvent_whenInvoked() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("TRIGGER_MAIN_CASE_FROM_GA");
        handler.execute(mockTask, externalTaskService);
        verify(coreCaseDataService).triggerEvent(1234567890123456L, CaseEvent.TRIGGER_MAIN_CASE_FROM_GA);
        verify(externalTaskService).complete(mockTask, null);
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
