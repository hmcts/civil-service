package uk.gov.hmcts.reform.civil.handler.callback.user;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import uk.gov.hmcts.reform.civil.config.NonEmptyJacksonInclusionConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import java.time.LocalDate;

import static org.junit.Assert.assertNull;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(classes = {
    ManageStayWATaskCallbackHandler.class,
    JacksonAutoConfiguration.class,
    NonEmptyJacksonInclusionConfiguration.class
})
class ManageStayWATaskCallbackHandlerTest extends BaseCallbackHandlerTest {

    @Autowired
    private ManageStayWATaskCallbackHandler handler;

    @Test
    void aboutToSubmitShouldClearManageStayUpdateRequestDateField() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setManageStayUpdateRequestDate(LocalDate.now());

        CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);

        var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);

        ObjectMapper mapper = JsonMapper.builderWithJackson2Defaults().build();

        CaseData updatedData = mapper.convertValue(response.getData(), CaseData.class);

        assertNull(updatedData.getManageStayUpdateRequestDate());
    }

}
