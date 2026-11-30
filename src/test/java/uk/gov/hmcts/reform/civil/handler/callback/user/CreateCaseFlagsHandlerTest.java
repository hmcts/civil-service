package uk.gov.hmcts.reform.civil.handler.callback.user;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.caseflags.FlagDetail;
import uk.gov.hmcts.reform.civil.model.caseflags.Flags;
import uk.gov.hmcts.reform.civil.utils.ElementUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.CREATE_CASE_FLAGS;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class CreateCaseFlagsHandlerTest extends BaseCallbackHandlerTest {

    private CreateCaseFlagsHandler handler;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        handler = new CreateCaseFlagsHandler(objectMapper);
    }

    @Test
    void shouldUpdateUrgentFlagWhenActiveAndCodeMatches() {
        FlagDetail flagDetail = new FlagDetail().setFlagCode("CF0007").setStatus("Active");
        Flags flags = new Flags().setDetails(ElementUtils.wrapElements(flagDetail));
        CaseData caseData = CaseData.builder().caseFlags(flags).build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
        // When
        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        Assertions.assertEquals("Yes", response.getData().get("urgentFlag"));
    }

    @Test
    void shouldNotUpdateUrgentFlagWhenActiveAndCodeMatches() {
        FlagDetail flagDetail = new FlagDetail().setFlagCode("CF0008").setStatus("Active");
        Flags flags = new Flags().setDetails(ElementUtils.wrapElements(flagDetail));
        CaseData caseData = CaseData.builder().caseFlags(flags).build();
        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
        // When
        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
        Assertions.assertEquals("No", response.getData().get("urgentFlag"));
    }

    @Test
    void handleEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).contains(CREATE_CASE_FLAGS);
    }
}
