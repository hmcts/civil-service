package uk.gov.hmcts.reform.civil.helpers.judgmentsonline;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.enums.DJPaymentTypeSelection;
import uk.gov.hmcts.reform.civil.enums.RepaymentFrequencyDJ;
import uk.gov.hmcts.reform.civil.model.Address;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentState;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.RegistrationInformation;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentAddress;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentDetails;
import uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentFrequency;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentPaymentPlan;
import uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentPlanSelection;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.PartyBuilder;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.AddressLinesMapper;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsAddressMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.calculateRepaymentBreakdownSummary;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.calculateRepaymentBreakdownSummaryWithoutClaimInterest;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.checkIfDateDifferenceIsGreaterThanDaysInMonth;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.clearJOCaseData;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.getClaimFeeOfJudgmentForDJ;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.getFixedCostsOfJudgmentForDJ;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.getMoneyValue;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.getPartialPayment;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.isDefaultJudgmentRequested;
import static uk.gov.hmcts.reform.civil.helpers.judgmentsonline.JudgmentsOnlineHelper.isNonDivergentForDJ;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;

public class JudgmentsOnlineHelperTest {

    public static final String REPAYMENT_SUMMARY_OBJECT = "The judgment will order dsfsdf ffdg to pay £1072.00, "
        + "including the claim fee and interest,"
        + " if applicable, as shown:\n### Claim amount \n"
        + " £1000.00\n ### Fixed cost amount"
        + " \n£102.00\n### Claim fee amount \n £70.00\n ## "
        + "Subtotal \n £1172.00\n\n ### Amount"
        + " already paid \n£100.00\n ## Total still owed \n £1072.00";

    @Test
    void test_validateIfFutureDate() {
        assertThat(JudgmentsOnlineHelper.validateIfFutureDate(LocalDate.now())).isFalse();
        assertThat(JudgmentsOnlineHelper.validateIfFutureDate(LocalDate.now().minusDays(3))).isFalse();
        assertThat(JudgmentsOnlineHelper.validateIfFutureDate(LocalDate.now().plusDays(3))).isTrue();
    }

    @Test
    void shouldCheckIfDateDifferenceIsGreaterThan31Days() {
        assertThat(checkIfDateDifferenceIsGreaterThanDaysInMonth(LocalDate.of(2026, 4,  5), LocalDate.of(2026, 4,  7))).isFalse();
        assertThat(checkIfDateDifferenceIsGreaterThanDaysInMonth(LocalDate.of(2026, 3,  5), LocalDate.of(2026, 4,  7))).isTrue();
    }

    @Test
    void checkIfNonDivergent() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued().build().toBuilder()
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().individual().build())
            .respondent2(new PartyBuilder().individual().build())
            .addRespondent2(YesOrNo.YES)
            .respondent2SameLegalRepresentative(YesOrNo.YES)
            .defendantDetailsSpec(new DynamicList().setValue(new DynamicListElement().setLabel("Both Defendants")))
            .build();
        assertThat(isNonDivergentForDJ(caseData)).isTrue();
    }

    @Test
    void checkIfDivergent() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued().build().toBuilder()
            .applicant1(new PartyBuilder().individual().build())
            .respondent1(new PartyBuilder().individual().build())
            .respondent2(new PartyBuilder().individual().build())
            .addRespondent2(YesOrNo.YES)
            .respondent2SameLegalRepresentative(YesOrNo.NO)
            .defendantDetailsSpec(new DynamicList().setValue(new DynamicListElement().setLabel("John Smith")))
            .build();
        assertThat(isNonDivergentForDJ(caseData)).isFalse();
    }

    @Test
    void shouldIdentifyDefaultJudgmentRequestedState() {
        CaseData caseData = CaseData.builder()
            .ccdState(CaseState.JUDGMENT_REQUESTED)
            .build();

        assertThat(isDefaultJudgmentRequested(caseData)).isTrue();
    }

    @Test
    void shouldReturnFalseWhenDefaultJudgmentNotRequested() {
        CaseData caseData = CaseData.builder()
            .ccdState(CaseState.CASE_PROGRESSION)
            .build();

        assertThat(isDefaultJudgmentRequested(caseData)).isFalse();
        assertThat(isDefaultJudgmentRequested(null)).isFalse();
    }

    @Test
    void testCostOfJudgmentForDJ() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued().build().toBuilder()
            .repaymentSummaryObject(
                REPAYMENT_SUMMARY_OBJECT)
            .build();
        assertThat(getFixedCostsOfJudgmentForDJ(caseData).add(getClaimFeeOfJudgmentForDJ(caseData)))
            .isEqualTo("172.00");
    }

    @Test
    void testPartialPayment() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued().build().toBuilder()
            .repaymentSummaryObject(
                REPAYMENT_SUMMARY_OBJECT)
            .partialPayment(YES)
            .partialPaymentAmount("15000")
            .build();

        assertThat(getPartialPayment(caseData)).isEqualTo("150.00");
    }

    @Test
    void testMoneyValue() {
        assertThat(getMoneyValue(null)).isEqualTo(BigDecimal.ZERO);
        assertThat(getMoneyValue("12.36")).isEqualTo("12.36");
    }

    @Test
    void testAddress() {
        Address inputAddress = new Address();
        inputAddress.setAddressLine1("sdjhvjdshvsjhdvjhdjkvheddadasdadasdadddadadaddsvjdhkhdskedevdhv");
        inputAddress.setAddressLine3("sdjhvjdshv sjhdvjhdjkvhdsv jdhkhdskvdhv");
        inputAddress.setAddressLine2("fdkbmkbklmklf kfmkvbfkvfl fbmkflbmklfmkfvfdkvfv mdvkfldfmfv");
        inputAddress.setPostCode("fhbfv");
        inputAddress.setPostTown("dfjbgjkhgjhgkjhdjkbh;hb;kjdkdfkgjdfkgkfgkldjgdf");
        inputAddress.setCounty("fdkgjblkfgjbklgj");
        inputAddress.setCountry("dfjnbgjkfbjkjkg");

        JudgmentAddress judgmentAddress = JudgmentsOnlineHelper
            .getJudgmentAddress(
                inputAddress,
                new RoboticsAddressMapper(new AddressLinesMapper())
            );
        assertThat(judgmentAddress).isNotNull();
        assertThat(judgmentAddress.getDefendantAddressLine1().length()).isLessThanOrEqualTo(35);
        assertThat(judgmentAddress.getDefendantAddressLine2().length()).isLessThanOrEqualTo(35);
        assertThat(judgmentAddress.getDefendantAddressLine3().length()).isLessThanOrEqualTo(35);
        assertThat(judgmentAddress.getDefendantAddressLine4().length()).isLessThanOrEqualTo(35);
        assertThat(judgmentAddress.getDefendantAddressLine5().length()).isLessThanOrEqualTo(35);
    }

    @Test
    void testWelshChar() {
        assertThat(JudgmentsOnlineHelper.removeWelshCharacters("TEST Welsh ˆ`´¨")).isEqualTo("TEST Welsh ");
    }

    @Test
    void testRepaymentBreakdownSummary() {
        BigDecimal interest = BigDecimal.TEN;
        JudgmentDetails activeJudgment = new JudgmentDetails()
            .setIssueDate(LocalDate.now())
            .setPaymentPlan(new JudgmentPaymentPlan()
                             .setType(PaymentPlanSelection.PAY_IMMEDIATELY))
            .setOrderedAmount("100")
            .setCosts("50")
            .setTotalAmount("150")
            .setClaimFeeAmount("55")
            .setAmountAlreadyPaid("10");

        assertThat(calculateRepaymentBreakdownSummary(activeJudgment, interest)).isNotNull();
    }

    @Test
    void testRepaymentBreakdownSummaryForImmediatePlan() {
        JudgmentDetails activeJudgment = new JudgmentDetails()
            .setIssueDate(LocalDate.now())
            .setPaymentPlan(new JudgmentPaymentPlan()
                             .setType(PaymentPlanSelection.PAY_IMMEDIATELY))
            .setOrderedAmount("100")
            .setCosts("50")
            .setTotalAmount("150")
            .setClaimFeeAmount("55")
            .setAmountAlreadyPaid("10");

        assertThat(calculateRepaymentBreakdownSummaryWithoutClaimInterest(activeJudgment, false)).isNotNull();
    }

    @Nested
    class IsJoRequested {
        @Test
        void shouldReturnTrueWhenJoRequestedAndFeatureEnabled() {
            FeatureToggleService featureToggleService = mock(FeatureToggleService.class);
            when(featureToggleService.isJudgmentBufferEnabled()).thenReturn(true);
            CaseData caseData = CaseData.builder().isJoRequested(YES).build();

            assertThat(JudgmentsOnlineHelper.isJoRequested(caseData, featureToggleService)).isTrue();
        }

        @Test
        void shouldReturnFalseWhenJoRequestedAndFeatureDisabled() {
            FeatureToggleService featureToggleService = mock(FeatureToggleService.class);
            when(featureToggleService.isJudgmentBufferEnabled()).thenReturn(false);
            CaseData caseData = CaseData.builder().isJoRequested(YES).build();

            assertThat(JudgmentsOnlineHelper.isJoRequested(caseData, featureToggleService)).isFalse();
        }

        @Test
        void shouldReturnFalseWhenJoNotRequestedAndFeatureEnabled() {
            FeatureToggleService featureToggleService = mock(FeatureToggleService.class);
            when(featureToggleService.isJudgmentBufferEnabled()).thenReturn(true);
            CaseData caseData = CaseData.builder().isJoRequested(YesOrNo.NO).build();

            assertThat(JudgmentsOnlineHelper.isJoRequested(caseData, featureToggleService)).isFalse();
        }
    }

    @Test
    void shouldClearJoCaseDataExceptIsJoRequested() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued().build();
        caseData.setActiveJudgment(new JudgmentDetails());
        caseData.setDefaultJudgementOverallTotal(BigDecimal.TEN);
        caseData.setJoDefendantName1("Defendant 1");
        caseData.setJoDJCreatedDate(LocalDateTime.now());
        caseData.setJoIsDisplayInJudgmentTab(YES);
        caseData.setJoIsLiveJudgmentExists(YES);
        caseData.setJoPaymentPlanSelected(PaymentPlanSelection.PAY_IMMEDIATELY);
        caseData.setJoRepaymentAmount("100");
        caseData.setJoRepaymentFrequency(PaymentFrequency.MONTHLY);
        caseData.setJoRepaymentStartDate(LocalDate.now());
        caseData.setJoRepaymentSummaryObject("jo repayment summary");
        caseData.setPartialPayment(YES);
        caseData.setPaymentConfirmationDecisionSpec(YES);
        caseData.setPaymentTypeSelection(DJPaymentTypeSelection.IMMEDIATELY);
        caseData.setRegistrationTypeRespondentOne(List.of(new Element<>(UUID.randomUUID(), new RegistrationInformation())));
        caseData.setRepaymentDate(LocalDate.now());
        caseData.setRepaymentDue("repayment due");
        caseData.setRepaymentFrequency(RepaymentFrequencyDJ.ONCE_ONE_MONTH);
        caseData.setRepaymentSuggestion("repayment suggestion");
        caseData.setRepaymentSummaryObject("repayment summary");
        caseData.setShowOldDJFixedCostsScreen(YES);
        caseData.setIsJoRequested(YES);

        CaseData clearedCaseData = clearJOCaseData(caseData);

        assertThat(clearedCaseData).isSameAs(caseData);
        assertThat(clearedCaseData.getIsJoRequested()).isEqualTo(YES);
        assertThat(clearedCaseData.getActiveJudgment()).isNull();
        assertThat(clearedCaseData.getDefaultJudgementOverallTotal()).isNull();
        assertThat(clearedCaseData.getJoDefendantName1()).isNull();
        assertThat(clearedCaseData.getJoDJCreatedDate()).isNull();
        assertThat(clearedCaseData.getJoIsDisplayInJudgmentTab()).isNull();
        assertThat(clearedCaseData.getJoIsLiveJudgmentExists()).isNull();
        assertThat(clearedCaseData.getJoPaymentPlanSelected()).isNull();
        assertThat(clearedCaseData.getJoRepaymentAmount()).isNull();
        assertThat(clearedCaseData.getJoRepaymentFrequency()).isNull();
        assertThat(clearedCaseData.getJoRepaymentStartDate()).isNull();
        assertThat(clearedCaseData.getJoRepaymentSummaryObject()).isNull();
        assertThat(clearedCaseData.getPartialPayment()).isNull();
        assertThat(clearedCaseData.getPaymentConfirmationDecisionSpec()).isNull();
        assertThat(clearedCaseData.getPaymentTypeSelection()).isNull();
        assertThat(clearedCaseData.getRegistrationTypeRespondentOne()).isNull();
        assertThat(clearedCaseData.getRepaymentDate()).isNull();
        assertThat(clearedCaseData.getRepaymentDue()).isNull();
        assertThat(clearedCaseData.getRepaymentFrequency()).isNull();
        assertThat(clearedCaseData.getRepaymentSuggestion()).isNull();
        assertThat(clearedCaseData.getRepaymentSummaryObject()).isNull();
        assertThat(clearedCaseData.getShowOldDJFixedCostsScreen()).isNull();
    }

    @Test
    void hasGrantedJudgmentIsFalseWhileTheJudgmentIsOnlyRequested() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.REQUESTED))
            .build();

        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isFalse();
    }

    @Test
    void hasGrantedJudgmentIsFalseWhileTheJudgmentIsPendingIssue() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.PENDING_ISSUE))
            .build();

        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isFalse();
    }

    @Test
    void hasGrantedJudgmentIsTrueOnceTheJudgmentIsIssued() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.ISSUED))
            .build();

        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isTrue();
    }

    @Test
    void hasGrantedJudgmentIsFalseWhenTheJudgmentHasBeenCancelled() {
        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(CaseDataBuilder.builder().build())).isFalse();
    }

    @Test
    void hasGrantedJudgmentIsTrueWhenTheJudgmentHasNoState() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails())
            .build();

        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isTrue();
    }

    @Test
    void hasGrantedJudgmentIsFalseWhenCaseDataIsNull() {
        assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(null)).isFalse();
    }

    @Test
    void isJudgmentAwaitingReleaseIsTrueWhileTheJudgmentIsRequested() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.REQUESTED))
            .build();

        assertThat(JudgmentsOnlineHelper.isJudgmentAwaitingRelease(caseData)).isTrue();
    }

    @Test
    void isJudgmentAwaitingReleaseIsTrueWhileTheJudgmentIsPendingIssue() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.PENDING_ISSUE))
            .build();

        assertThat(JudgmentsOnlineHelper.isJudgmentAwaitingRelease(caseData)).isTrue();
    }

    @Test
    void isJudgmentAwaitingReleaseIsFalseOnceTheJudgmentIsIssued() {
        CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
            .activeJudgment(new JudgmentDetails().setState(JudgmentState.ISSUED))
            .build();

        assertThat(JudgmentsOnlineHelper.isJudgmentAwaitingRelease(caseData)).isFalse();
    }

    @Test
    void isJudgmentAwaitingReleaseIsFalseWhenThereIsNoJudgmentRecord() {
        assertThat(JudgmentsOnlineHelper.isJudgmentAwaitingRelease(CaseDataBuilder.builder().build())).isFalse();
    }

    @Test
    void isJudgmentAwaitingReleaseIsFalseWhenCaseDataIsNull() {
        assertThat(JudgmentsOnlineHelper.isJudgmentAwaitingRelease(null)).isFalse();
    }

    @Test
    void hasGrantedJudgmentIsFalseForEveryUngrantedState() {
        for (JudgmentState state : new JudgmentState[]{JudgmentState.REQUESTED, JudgmentState.PENDING_ISSUE}) {
            CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
                .activeJudgment(new JudgmentDetails().setState(state))
                .build();

            assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isFalse();
        }
    }

    @Test
    void hasGrantedJudgmentIsTrueForStatesBeyondIssued() {
        for (JudgmentState state : new JudgmentState[]{JudgmentState.ISSUED, JudgmentState.MODIFIED,
            JudgmentState.SATISFIED, JudgmentState.CANCELLED}) {
            CaseData caseData = CaseDataBuilder.builder().build().toBuilder()
                .activeJudgment(new JudgmentDetails().setState(state))
                .build();

            assertThat(JudgmentsOnlineHelper.hasGrantedJudgment(caseData)).isTrue();
        }
    }
}
