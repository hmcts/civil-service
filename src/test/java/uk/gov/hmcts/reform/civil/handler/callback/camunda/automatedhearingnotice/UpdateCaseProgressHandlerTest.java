package uk.gov.hmcts.reform.civil.handler.callback.camunda.automatedhearingnotice;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static uk.gov.hmcts.reform.civil.enums.CaseState.HEARING_READINESS;

class UpdateCaseProgressHandlerTest extends BaseCallbackHandlerTest {

    @Test
    void shouldMoveScheduledHearingToReadiness() {
        var caseData = CaseDataBuilder.builder().build();
        var params = callbackParamsOf(caseData, CallbackType.ABOUT_TO_SUBMIT);
        var response = (AboutToStartOrSubmitCallbackResponse) new UpdateCaseProgressHandler().handle(params);

        assertEquals(HEARING_READINESS.name(), response.getState());
    }
}
