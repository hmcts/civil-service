package uk.gov.hmcts.reform.civil.handler.callback.user;

import tools.jackson.databind.ObjectMapper;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.enums.FeeType;
import uk.gov.hmcts.reform.civil.enums.NoRemissionDetailsSummary;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.citizenui.HelpWithFeesDetails;
import uk.gov.hmcts.reform.civil.model.citizenui.HelpWithFeesMoreInformation;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import java.time.LocalDate;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.MID;
import static uk.gov.hmcts.reform.civil.callback.CallbackType.ABOUT_TO_SUBMIT;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.MORE_INFORMATION_HWF;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.NOTIFY_LIP_CLAIMANT_HWF_OUTCOME;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class MoreInformationHwfCallbackHandlerTest extends BaseCallbackHandlerTest {

    private MoreInformationHwfCallbackHandler handler;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        handler = new MoreInformationHwfCallbackHandler(JsonMapper.builderWithJackson2Defaults().build());
        objectMapper = JsonMapper.builderWithJackson2Defaults().build();
    }

    @Nested
    class MidCallback {

        @Test
        void shouldValidationMoreInformationClaimIssued_withInvalidDate() {
            //Given
            CaseData caseData = CaseDataBuilder.builder().build();
            HelpWithFeesMoreInformation helpWithFeesMoreInformation = new HelpWithFeesMoreInformation();
            helpWithFeesMoreInformation.setHwFMoreInfoDocumentDate(LocalDate.now());
            caseData.setHelpWithFeesMoreInformationClaimIssue(helpWithFeesMoreInformation);
            //When
            CallbackParams params = callbackParamsOf(caseData, MID, "more-information-hwf");
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            Assertions.assertThat(response.getErrors()).containsExactly("Documents date must be future date");
        }

        @Test
        void shouldValidationMoreInformationHearing_withInvalidDate() {
            //Given
            CaseData caseData = CaseDataBuilder.builder().build();
            caseData.setHwfFeeType(FeeType.HEARING);
            HelpWithFeesMoreInformation helpWithFeesMoreInformation = new HelpWithFeesMoreInformation();
            helpWithFeesMoreInformation.setHwFMoreInfoDocumentDate(LocalDate.now());
            caseData.setHelpWithFeesMoreInformationHearing(helpWithFeesMoreInformation);
            //When
            CallbackParams params = callbackParamsOf(caseData, MID, "more-information-hwf");
            AboutToStartOrSubmitCallbackResponse response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            Assertions.assertThat(response.getErrors()).containsExactly("Documents date must be future date");
        }
    }

    @Nested
    class AboutToSubmitCallback {
        @Test
        void shouldCallSubmitMoreInformationHwfAboutToSubmitClaimIssued() {
            //Given
            HelpWithFeesDetails hwfeeDetails = new HelpWithFeesDetails();
            hwfeeDetails.setHwfCaseEvent(MORE_INFORMATION_HWF);
            hwfeeDetails.setNoRemissionDetailsSummary(NoRemissionDetailsSummary.FEES_REQUIREMENT_NOT_MET);
            CaseData caseData = CaseDataBuilder.builder().build();
            caseData.setClaimIssuedHwfDetails(hwfeeDetails);
            caseData.setHwfFeeType(FeeType.CLAIMISSUED);
            //When
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            assertThat(response).isNotNull();
            CaseData data = objectMapper.convertValue(response.getData(), CaseData.class);
            Assertions.assertThat(data.getClaimIssuedHwfDetails().getHwfReferenceNumber()).isNull();
            Assertions.assertThat(data.getBusinessProcess().getCamundaEvent()).isEqualTo(NOTIFY_LIP_CLAIMANT_HWF_OUTCOME.toString());
            Assertions.assertThat(data.getClaimIssuedHwfDetails().getHwfCaseEvent()).isEqualTo(MORE_INFORMATION_HWF);
        }

        @Test
        void shouldCallSubmitMoreInformationHwfAboutToSubmitHearing() {
            //Given
            HelpWithFeesDetails hwfeeDetails = new HelpWithFeesDetails();
            hwfeeDetails.setHwfCaseEvent(MORE_INFORMATION_HWF);
            hwfeeDetails.setNoRemissionDetailsSummary(NoRemissionDetailsSummary.FEES_REQUIREMENT_NOT_MET);
            CaseData caseData = CaseDataBuilder.builder().build();
            caseData.setHearingHwfDetails(hwfeeDetails);
            caseData.setHwfFeeType(FeeType.HEARING);
            //When
            CallbackParams params = callbackParamsOf(caseData, ABOUT_TO_SUBMIT);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            assertThat(response).isNotNull();
        }
    }
}
