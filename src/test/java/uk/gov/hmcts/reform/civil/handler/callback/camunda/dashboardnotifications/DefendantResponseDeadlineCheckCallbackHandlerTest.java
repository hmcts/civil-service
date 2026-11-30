package uk.gov.hmcts.reform.civil.handler.callback.camunda.dashboardnotifications;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
public class DefendantResponseDeadlineCheckCallbackHandlerTest extends BaseCallbackHandlerTest {

    @InjectMocks
    private DefendantResponseDeadlineCheckCallbackHandler handler;

    @Mock
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        handler = new DefendantResponseDeadlineCheckCallbackHandler(objectMapper);
    }

    @Nested
    class AboutToStartCallback {

        @Test
        void shouldReturnRespondent1ResponseDeadlineChecked_WhenInvoked() {
            CaseData caseData = CaseDataBuilder.builder().atStateApplicantRespondToDefenceAndProceed().build();
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

            assertThat(response.getData())
                .containsEntry("respondent1ResponseDeadlineChecked", "Yes");
        }
    }
}
