package uk.gov.hmcts.reform.civil.handler.callback.user.respondtoclaimspeccallbackhandlertasks;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class HandleRespondentResponseTypeForSpecTest {

    @InjectMocks
    private HandleRespondentResponseTypeForSpec handleRespondentResponseTypeForSpec;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        handleRespondentResponseTypeForSpec = new HandleRespondentResponseTypeForSpec(objectMapper);
    }

    private void assertSpecDefenceFullAdmittedRequired(CaseData caseData, Object expectedValue) {
        CallbackParams callbackParams = new CallbackParams().caseData(caseData);
        CallbackResponse response = handleRespondentResponseTypeForSpec.execute(callbackParams);

        Map<String, Object> responseData = ((AboutToStartOrSubmitCallbackResponse) response).getData();

        CaseData updatedCaseData = objectMapper.convertValue(responseData, CaseData.class);

        assertEquals(expectedValue, updatedCaseData.getSpecDefenceFullAdmittedRequired());
    }

    @Test
    void shouldSetSpecDefenceFullAdmittedRequiredToNoWhenNotFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .build();

        assertSpecDefenceFullAdmittedRequired(caseData, NO);
    }

    @Test
    void shouldNotChangeSpecDefenceFullAdmittedRequiredWhenFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setRespondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setRespondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION);
        caseData.setSpecDefenceFullAdmittedRequired(YES);

        assertSpecDefenceFullAdmittedRequired(caseData, YES);
    }

    @Test
    void shouldSetSpecDefenceFullAdmittedRequiredToNoWhenRespondent2ResponseTypeIsNull() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(null)
                .build();

        assertSpecDefenceFullAdmittedRequired(caseData, NO);
    }

    @Test
    void shouldSetSpecDefenceFullAdmittedRequiredToNoWhenRespondent2ResponseTypeIsNotFullAdmission() {
        CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .respondent2ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
                .build();

        assertSpecDefenceFullAdmittedRequired(caseData, NO);
    }
}
