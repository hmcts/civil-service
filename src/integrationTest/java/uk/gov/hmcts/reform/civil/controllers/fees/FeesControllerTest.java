package uk.gov.hmcts.reform.civil.controllers.fees;

import tools.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Fee;
import uk.gov.hmcts.reform.civil.model.Fee2Dto;
import uk.gov.hmcts.reform.civil.model.FeeVersionDto;
import uk.gov.hmcts.reform.civil.model.FlatAmountDto;
import uk.gov.hmcts.reform.civil.model.citizenui.GeneralApplicationFeeRequest;
import uk.gov.hmcts.reform.civil.service.FeesService;
import uk.gov.hmcts.reform.civil.service.GeneralAppFeesService;
import uk.gov.hmcts.reform.civil.utils.InterestCalculator;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import tools.jackson.databind.json.JsonMapper;

public class FeesControllerTest extends BaseIntegrationTest {

    private static final String FEES_RANGES_URL = "/fees/ranges";
    private static final String FEES_CLAIM_URL = "/fees/claim/{claimAmount}";
    private static final String FEES_CLAIM_CALCULATE_INTEREST_URL = "/fees/claim/calculate-interest";
    private static final String FEES_HEARING_URL = "/fees/hearing/{claimAmount}";
    private static final String FEES_GA_URL = "/fees/general-application";

    @MockitoBean
    private FeesService feesService;

    @MockitoBean
    private InterestCalculator interestCalculator;

    @MockitoBean
    private GeneralAppFeesService gaFeesService;
    private ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    @Test
    @SneakyThrows
    public void shouldReturnClaimFee() {
        Fee response = buildFeeResponse();
        when(feesService.getFeeDataByTotalClaimAmount(new BigDecimal("7000"))).thenReturn(response);
        doGet(BEARER_TOKEN, FEES_CLAIM_URL, 7000)
            .andExpect(content().json(toJson(response)))
            .andExpect(status().isOk());
    }

    @Test
    @SneakyThrows
    public void shouldReturnClaimInterestToDate() {
        CaseData caseData = CaseData.builder().build();
        when(interestCalculator.getInterestValidationErrors(any(CaseData.class))).thenReturn(List.of());
        when(interestCalculator.calculateInterest(any(CaseData.class))).thenReturn(new BigDecimal("0.1"));
        doPost(BEARER_TOKEN, caseData, FEES_CLAIM_CALCULATE_INTEREST_URL, caseData)
            .andExpect(content().json("0.1"))
            .andExpect(status().isOk());
    }

    @Test
    @SneakyThrows
    public void shouldReturnBadRequestWhenInterestRateIsNegative() {
        CaseData caseData = CaseData.builder().build();
        when(interestCalculator.getInterestValidationErrors(any(CaseData.class)))
            .thenReturn(List.of("Enter a positive interest rate"));
        doPost(BEARER_TOKEN, caseData, FEES_CLAIM_CALCULATE_INTEREST_URL, caseData)
            .andExpect(status().isBadRequest());
    }

    @Test
    @SneakyThrows
    public void shouldReturnHearingFee() {
        Fee response = buildFeeResponse();
        when(feesService.getHearingFeeDataByTotalClaimAmount(new BigDecimal("7000"))).thenReturn(response);
        doGet(BEARER_TOKEN, FEES_HEARING_URL, 7000)
            .andExpect(content().json(toJson(response)))
            .andExpect(status().isOk());
    }

    @Test
    @SneakyThrows
    public void shouldReturnGeneralApplicationFee() {
        Fee response = buildFeeResponse();
        when(gaFeesService.getFeeForGALiP(List.of(GeneralApplicationTypes.EXTEND_TIME), true, false, null)).thenReturn(
            response);
        GeneralApplicationFeeRequest feeRequest =
            new GeneralApplicationFeeRequest().setApplicationTypes((List.of(GeneralApplicationTypes.EXTEND_TIME)))
                .setWithConsent(true).setWithNotice(false);
        mockMvc.perform(
                MockMvcRequestBuilders.post(FEES_GA_URL)
                    .header(HttpHeaders.AUTHORIZATION, BEARER_TOKEN)
                    .content(objectMapper.writeValueAsString(feeRequest))
                    .contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json(toJson(response)))
            .andExpect(status().isOk());
    }

    @Test
    @SneakyThrows
    public void shouldReturnFeeRanges() {
        Fee2Dto[] response = buildFeeRangeResponse();
        when(feesService.getFeeRange()).thenReturn(List.of(response));
        doGet(BEARER_TOKEN, FEES_RANGES_URL)
            .andExpect(content().json(toJson(response)))
            .andExpect(status().isOk());
    }

    private Fee2Dto[] buildFeeRangeResponse() {
        return new Fee2Dto[]{
            new Fee2Dto()
                .setMinRange(new BigDecimal("0.1"))
                .setMaxRange(new BigDecimal("300"))
                .setCurrentVersion(new FeeVersionDto()
                                       .setFlatAmount(new FlatAmountDto()
                                                          .setAmount(new BigDecimal("35"))))
        };
    }

    private Fee buildFeeResponse() {
        return new Fee(new BigDecimal("1000"), "123", "1");
    }

}
