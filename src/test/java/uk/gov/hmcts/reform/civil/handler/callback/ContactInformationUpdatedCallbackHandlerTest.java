package uk.gov.hmcts.reform.civil.handler.callback;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.handler.callback.camunda.ContactInformationUpdatedCallbackHandler;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ContactDetailsUpdatedEvent;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.CONTACT_INFORMATION_UPDATED;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class ContactInformationUpdatedCallbackHandlerTest extends BaseCallbackHandlerTest {

    @Mock
    private CamundaRuntimeClient camundaRuntimeClient;

    private ContactInformationUpdatedCallbackHandler handler;

    @BeforeEach
    void setup() {
        ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        handler = new ContactInformationUpdatedCallbackHandler(camundaRuntimeClient, objectMapper);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldClearContactDetailsUpdatedEventFieldFromCaseData_andSetExpectedCamundaVars(boolean submittedByCaseworker) {
        String processId = "process-id";
        BusinessProcess businessProcess = new BusinessProcess();
        businessProcess.setProcessInstanceId(processId);
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setBusinessProcess(businessProcess);
        ContactDetailsUpdatedEvent contactDetailsUpdatedEvent = new ContactDetailsUpdatedEvent();
        contactDetailsUpdatedEvent.setSummary("Summary");
        contactDetailsUpdatedEvent.setDescription("Description");
        contactDetailsUpdatedEvent.setSubmittedByCaseworker(submittedByCaseworker ? YES : NO);
        caseData.setContactDetailsUpdatedEvent(contactDetailsUpdatedEvent);

        CallbackParams params = callbackParamsOf(caseData, CONTACT_INFORMATION_UPDATED, ABOUT_TO_SUBMIT);

        AboutToStartOrSubmitCallbackResponse result = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        assertNotNull(result);
        assertNotNull(result.getData());
        verify(camundaRuntimeClient).setProcessVariable(processId, "submittedByCaseworker", submittedByCaseworker);
        assertNull(result.getData().get("contactDetailsUpdatedEvent"));
    }

    @Test
    void shouldReturnExpectedCamundaActivityId() {
        CaseData caseData = CaseDataBuilder.builder().build();
        String activityId = handler.camundaActivityId(callbackParamsOf(caseData, CONTACT_INFORMATION_UPDATED, ABOUT_TO_SUBMIT));
        assertEquals("ContactInformationUpdated", activityId);
    }

}
