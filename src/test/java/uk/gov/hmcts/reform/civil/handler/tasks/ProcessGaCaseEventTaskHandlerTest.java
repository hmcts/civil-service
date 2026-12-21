package uk.gov.hmcts.reform.civil.handler.tasks;

import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.client.task.ExternalTaskService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.exceptions.InvalidCaseDataException;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;
import uk.gov.hmcts.reform.civil.service.VaryJudgmentTaskService;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(SpringExtension.class)
public class ProcessGaCaseEventTaskHandlerTest {

    @Mock
    private ExternalTask mockTask;

    @Mock
    private ExternalTaskService externalTaskService;

    @Mock
    private VaryJudgmentTaskService varyJudgmentTaskService;

    private ProcessGaCaseEventTaskHandler handler;

    @BeforeEach
    void init() {
        handler = new ProcessGaCaseEventTaskHandler(
            new ExternalTaskCompletionService(), varyJudgmentTaskService, configuredEventProperties()
        );
    }

    @Test
    void shouldDelegateToServiceAndCompleteCamundaTask() {
        givenVaryApplication();
        when(mockTask.getTopicName()).thenReturn("test");
        when(mockTask.getWorkerId()).thenReturn("worker");

        assertTrue(handler.isRetryGuarded());
        handler.execute(mockTask, externalTaskService);

        verify(varyJudgmentTaskService).triggerForApplication("1234567890123456", "9876543210123456");
        verify(externalTaskService).complete(mockTask, null);
    }

    @Test
    void shouldRejectMissingApplicationId() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("TRIGGER_MAIN_CASE_FROM_GA");

        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(varyJudgmentTaskService);
    }

    private void givenVaryApplication() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("TRIGGER_MAIN_CASE_FROM_GA");
        when(mockTask.getVariable("caseId")).thenReturn(9876543210123456L);
    }

    @Test
    void shouldRejectMissingParentLink() {
        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(varyJudgmentTaskService);
    }

    @Test
    void shouldRejectUnexpectedEvent() {
        when(mockTask.getVariable("generalAppParentCaseLink")).thenReturn("1234567890123456");
        when(mockTask.getVariable("caseEvent")).thenReturn("OTHER");
        assertThrows(InvalidCaseDataException.class, () -> handler.handleTask(mockTask));
        verifyNoInteractions(varyJudgmentTaskService);
    }

    private static EventProperties configuredEventProperties() {
        EventProperties properties = new EventProperties();
        properties.setRetryCount(3);
        return properties;
    }

}
