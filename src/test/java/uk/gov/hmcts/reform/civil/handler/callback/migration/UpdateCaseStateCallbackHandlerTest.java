package uk.gov.hmcts.reform.civil.handler.callback.migration;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import tools.jackson.databind.json.JsonMapper;

class UpdateCaseStateCallbackHandlerTest {

    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();
    private UpdateCaseStateCallbackHandler handler;

    @BeforeEach
    void setUp() {
        handler = new UpdateCaseStateCallbackHandler(objectMapper);
    }

    @Test
    void shouldReturnResponseWithState_whenNextStateIsPresent() {
        // Given
        String nextState = "AWAITING_APPLICANT_INTENTION";
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setNextState(nextState);

        CallbackParams params = mock(CallbackParams.class);
        when(params.getCaseData()).thenReturn(caseData);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getCaseData()).thenReturn(caseData);

        // When
        AboutToStartOrSubmitCallbackResponse response =
            (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        // Then
        assertThat(response.getState()).isEqualTo(nextState);
        assertThat(response.getData()).doesNotContainEntry("nextState", nextState);
    }

    @Test
    void shouldReturnResponseWithoutState_whenNextStateIsNull() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setNextState(null);

        CallbackParams params = mock(CallbackParams.class);
        when(params.getCaseData()).thenReturn(caseData);
        when(params.getType()).thenReturn(CallbackType.ABOUT_TO_SUBMIT);
        when(params.getCaseData()).thenReturn(caseData);

        // When
        AboutToStartOrSubmitCallbackResponse response =
            (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        // Then
        assertThat(response.getState()).isNull();
        assertThat(response.getData().get("nextState")).isNull();
    }

    @Test
    void shouldHandleOnlyUpdateCaseDataEvent() {
        // Then
        assertThat(handler.handledEvents())
            .hasSize(1)
            .first()
            .extracting(Enum::name)
            .isEqualTo("UPDATE_CASE_DATA");
    }
}
