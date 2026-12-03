package uk.gov.hmcts.reform.civil.handler.callback.user;

import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.civil.callback.CallbackParams;
import uk.gov.hmcts.reform.civil.callback.CallbackType;
import uk.gov.hmcts.reform.civil.enums.FeeType;
import uk.gov.hmcts.reform.civil.enums.NoRemissionDetailsSummary;
import uk.gov.hmcts.reform.civil.handler.callback.BaseCallbackHandlerTest;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Fee;
import uk.gov.hmcts.reform.civil.model.citizenui.HelpWithFeesDetails;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.citizen.HWFFeePaymentOutcomeService;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.NO_REMISSION_HWF;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
public class NoRemissionHWFCallbackHandlerTest extends BaseCallbackHandlerTest {

    private NoRemissionHWFCallbackHandler handler;
    private ObjectMapper objectMapper;
    @Mock
    private HWFFeePaymentOutcomeService hwfService;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builderWithJackson2Defaults().build();
        handler = new NoRemissionHWFCallbackHandler(objectMapper, hwfService);
    }

    @Test
    void handleEventsReturnsTheExpectedCallbackEvent() {
        assertThat(handler.handledEvents()).contains(NO_REMISSION_HWF);
    }

    @Nested
    class AboutToSubmitCallback {
        @Test
        void shouldUpdateNoRemissionDataForClaimFee() {
            HelpWithFeesDetails hwfeeDetails = new HelpWithFeesDetails();
            hwfeeDetails.setHwfCaseEvent(NO_REMISSION_HWF);
            hwfeeDetails.setNoRemissionDetails("no remission");
            hwfeeDetails.setNoRemissionDetailsSummary(NoRemissionDetailsSummary.FEES_REQUIREMENT_NOT_MET);

            CaseData caseData = CaseDataBuilder.builder().build();
            caseData.setClaimFee(new Fee().setCalculatedAmountInPence(BigDecimal.valueOf(10000)).setCode("OOOCM002"));
            caseData.setClaimIssuedHwfDetails(hwfeeDetails);
            caseData.setHwfFeeType(FeeType.CLAIMISSUED);
            CallbackParams params = callbackParamsOf(caseData, CallbackType.ABOUT_TO_SUBMIT);
            //When
            when(hwfService.updateOutstandingFee(any(), any())).thenReturn(caseData);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            CaseData updatedData = objectMapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getClaimIssuedHwfDetails()).isEqualTo(hwfeeDetails);
        }

        @Test
        void shouldUpdateNoRemissionDataForHearingFee() {
            HelpWithFeesDetails hwfeeDetails = new HelpWithFeesDetails();
            hwfeeDetails.setHwfCaseEvent(NO_REMISSION_HWF);
            hwfeeDetails.setNoRemissionDetails("no remission");
            hwfeeDetails.setNoRemissionDetailsSummary(NoRemissionDetailsSummary.FEES_REQUIREMENT_NOT_MET);

            CaseData caseData = CaseDataBuilder.builder().build();
            caseData.setHearingHwfDetails(hwfeeDetails);
            caseData.setHearingFee(new Fee().setCalculatedAmountInPence(BigDecimal.valueOf(30000)));
            caseData.setHwfFeeType(FeeType.HEARING);
            CallbackParams params = callbackParamsOf(caseData, CallbackType.ABOUT_TO_SUBMIT);
            //When
            when(hwfService.updateOutstandingFee(any(), any())).thenReturn(caseData);
            var response = (AboutToStartOrSubmitCallbackResponse) handler.handle(params);
            //Then
            CaseData updatedData = objectMapper.convertValue(response.getData(), CaseData.class);
            assertThat(updatedData.getHearingHwfDetails()).isEqualTo(hwfeeDetails);
        }
    }
}
