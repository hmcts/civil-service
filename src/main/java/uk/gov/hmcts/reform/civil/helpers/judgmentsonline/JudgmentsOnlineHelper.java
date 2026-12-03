package uk.gov.hmcts.reform.civil.helpers.judgmentsonline;

import org.jetbrains.annotations.NotNull;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.MultiPartyScenario;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.Address;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Fee;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentAddress;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentDetails;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentState;
import uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentPlanSelection;
import uk.gov.hmcts.reform.civil.model.robotics.RoboticsAddress;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.robotics.mapper.RoboticsAddressMapper;
import uk.gov.hmcts.reform.civil.utils.InterestCalculator;
import uk.gov.hmcts.reform.civil.utils.MonetaryConversions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.math.BigDecimal.ZERO;
import static java.util.Optional.ofNullable;

public class JudgmentsOnlineHelper {

    private static final String ERROR_MESSAGE_DATE_PAID_BY_MUST_BE_IN_FUTURE = "Date the judgment will be paid by must be in the future";
    private static final String ERROR_MESSAGE_DATE_FIRST_INSTALMENT_MUST_BE_IN_FUTURE = "Date of first instalment must be in the future";
    private static final String ERROR_MESSAGE_DATE_ORDER_MUST_BE_IN_PAST = "Date judge made the order must be in the past";

    private static final String REGEX = "[ˆ`´¨]";

    private JudgmentsOnlineHelper() {
    }

    public static boolean validateIfFutureDate(LocalDate date) {
        LocalDate today = LocalDate.now();
        return date.isAfter(today);
    }

    public static boolean checkIfDateDifferenceIsGreaterThanDaysInMonth(LocalDate firstDate, LocalDate secondDate) {
        return ChronoUnit.DAYS.between(firstDate, secondDate) > firstDate.lengthOfMonth();
    }

    public static List<String> validateMidCallbackData(CaseData caseData) {

        List<String> errors = new ArrayList<>();
        boolean isOrderMadeFutureDate =
            JudgmentsOnlineHelper.validateIfFutureDate(caseData.getJoOrderMadeDate());
        if (isOrderMadeFutureDate) {
            errors.add(ERROR_MESSAGE_DATE_ORDER_MUST_BE_IN_PAST);
        }
        if (caseData.getJoPaymentPlan().getType().equals(PaymentPlanSelection.PAY_BY_DATE)) {
            boolean isFutureDate =
                JudgmentsOnlineHelper.validateIfFutureDate(caseData.getJoPaymentPlan().getPaymentDeadlineDate());
            if (!isFutureDate) {
                errors.add(ERROR_MESSAGE_DATE_PAID_BY_MUST_BE_IN_FUTURE);
            }
        } else if (caseData.getJoPaymentPlan().getType().equals(PaymentPlanSelection.PAY_IN_INSTALMENTS)) {
            boolean isFutureDate =
                JudgmentsOnlineHelper.validateIfFutureDate(caseData.getJoInstalmentDetails().getStartDate());
            if (!isFutureDate) {
                errors.add(ERROR_MESSAGE_DATE_FIRST_INSTALMENT_MUST_BE_IN_FUTURE);
            }
        }
        return errors;
    }

    public static boolean isNonDivergentForDJ(CaseData caseData) {
        return  MultiPartyScenario.isOneVOne(caseData)
            || MultiPartyScenario.isTwoVOne(caseData)
            || (ofNullable(caseData.getRespondent2()).isPresent()
            && ofNullable(caseData.getDefendantDetailsSpec()).isPresent()
            && ofNullable(caseData.getDefendantDetailsSpec().getValue()).isPresent()
            && caseData.getDefendantDetailsSpec().getValue().getLabel().startsWith("Both"));
    }

    public static boolean isNonDivergentForJBA(CaseData caseData) {
        return  MultiPartyScenario.isOneVOne(caseData)
            || MultiPartyScenario.isTwoVOne(caseData)
            || caseData.isLRvLipOneVOne();
    }

    public static boolean isDefaultJudgmentRequested(CaseData caseData) {
        return caseData != null
            && CaseState.JUDGMENT_REQUESTED.equals(caseData.getCcdState());
    }

    /**
     * A judgment that the judgment buffer is still holding, so it has been requested but not yet granted.
     *
     * <p>Weaker than {@link #hasGrantedJudgment}, which also treats an absent judgment record as not
     * granted. Use this where a judgment record is not reliably present for cases that should still be
     * reported.</p>
     */
    public static boolean isJudgmentAwaitingRelease(CaseData caseData) {
        return caseData != null
            && ofNullable(caseData.getActiveJudgment())
            .map(judgment -> JudgmentState.REQUESTED.equals(judgment.getState())
                || JudgmentState.PENDING_ISSUE.equals(judgment.getState()))
            .orElse(false);
    }

    /**
     * Whether a judgment has actually been granted, as opposed to merely requested or since cancelled.
     *
     * <p>Two cases must not be reported downstream. A judgment held by the judgment buffer sits in
     * REQUESTED until it is released, when it becomes ISSUED. And if the defendant responds inside that
     * window the judgment is cancelled, at which point {@link #clearJOCaseData} nulls activeJudgment and
     * the other judgment fields. Neither is a granted judgment.</p>
     *
     * <p>This keys off activeJudgment rather than defendantDetailsSpec, which records that the claimant
     * started the request journey and is never cleared, so it survives a cancellation and cannot tell the
     * two apart. It also keys off the judgment rather than the case state, because a case can leave
     * JUDGMENT_REQUESTED for unrelated reasons such as a stay.</p>
     */
    public static boolean hasGrantedJudgment(CaseData caseData) {
        return caseData != null
            && ofNullable(caseData.getActiveJudgment())
            .map(judgment -> !JudgmentState.REQUESTED.equals(judgment.getState())
                && !JudgmentState.PENDING_ISSUE.equals(judgment.getState()))
            .orElse(false);
    }

    public static BigDecimal getClaimFeeOfJudgmentForDJ(CaseData data) {

        if (data.getOutstandingFeeInPounds() != null) {
            return data.getOutstandingFeeInPounds();
        }

        String repaymentSummary = data.getRepaymentSummaryObject();
        BigDecimal claimCost = null;

        if (repaymentSummary != null) {
            Pattern pattern = Pattern.compile(
                "Claim fee amount\\s*£\\s*([\\d,]+(?:\\.\\d{1,2})?)"
            );

            Matcher matcher = pattern.matcher(repaymentSummary);

            if (matcher.find()) {
                claimCost = new BigDecimal(
                    matcher.group(1).replace(",", "")
                );
            }
        }

        return claimCost != null ? claimCost : ZERO;
    }

    public static BigDecimal getFixedCostsOfJudgmentForDJ(CaseData data) {
        String repaymentSummary = data.getRepaymentSummaryObject();

        if (repaymentSummary == null) {
            return BigDecimal.ZERO;
        }

        Pattern pattern = Pattern.compile(
            "Fixed cost amount\\s*£\\s*([\\d,]+\\.\\d{2})"
        );

        Matcher matcher = pattern.matcher(repaymentSummary);

        if (matcher.find()) {
            return new BigDecimal(
                matcher.group(1).replace(",", "")
            );
        }

        return BigDecimal.ZERO;
    }

    public static BigDecimal getDebtAmount(CaseData caseData, InterestCalculator interestCalculator) {
        BigDecimal interest = interestCalculator.calculateInterest(caseData);
        var subTotal = caseData.getTotalClaimAmount()
            .add(interest);
        subTotal = subTotal.subtract(getPartialPayment(caseData));

        return subTotal;
    }

    @NotNull
    public static BigDecimal getJudgmentAmount(CaseData caseData, InterestCalculator interestCalculator) {
        BigDecimal judgmentAmount = calculateJudgmentAmountForFixedCosts(caseData, interestCalculator)
            .add(JudgmentsOnlineHelper.getFixedCostsOnCommencement(caseData)).add(getClaimFeePounds(caseData, caseData.getClaimFee()));
        return judgmentAmount;
    }

    public static BigDecimal getClaimFeePounds(CaseData caseData, Fee claimfee) {
        BigDecimal claimFeePounds;
        if (caseData.getOutstandingFeeInPounds() != null) {
            claimFeePounds = caseData.getOutstandingFeeInPounds();
        } else {
            claimFeePounds = MonetaryConversions.penniesToPounds(claimfee.getCalculatedAmountInPence());
        }
        return claimFeePounds;
    }

    private static BigDecimal calculateJudgmentAmountForFixedCosts(CaseData caseData, InterestCalculator interestCalculator) {
        BigDecimal interest = interestCalculator.calculateInterest(caseData);

        BigDecimal subTotal = caseData.getTotalClaimAmount().add(interest);
        BigDecimal partialPaymentPounds = getPartialPayment(caseData);
        return calculateOverallTotal(partialPaymentPounds, subTotal);
    }

    private static BigDecimal calculateOverallTotal(BigDecimal partialPaymentPounds, BigDecimal subTotal) {
        return subTotal.subtract(partialPaymentPounds);
    }

    public static BigDecimal getFixedCostsOnCommencement(CaseData caseData) {
        BigDecimal fixedCostsCommencement = BigDecimal.valueOf(0);
        if (caseData.getFixedCosts() != null && YesOrNo.YES.equals(caseData.getFixedCosts().getClaimFixedCosts())) {
            fixedCostsCommencement = MonetaryConversions.penniesToPounds(BigDecimal.valueOf(Integer.parseInt(
                caseData.getFixedCosts().getFixedCostAmount())));
        }
        return fixedCostsCommencement;
    }

    public static BigDecimal getPartialPayment(CaseData caseData) {

        BigDecimal partialPaymentPounds = new BigDecimal(0);
        //Check if partial payment was selected by user, and assign value if so.
        if (caseData.getPartialPaymentAmount() != null) {
            var partialPaymentPennies = new BigDecimal(caseData.getPartialPaymentAmount());
            partialPaymentPounds = MonetaryConversions.penniesToPounds(partialPaymentPennies);
        }
        return partialPaymentPounds;
    }

    public static BigDecimal getMoneyValue(String val) {
        return val != null ? new BigDecimal(val) : ZERO;
    }

    @NotNull
    public static String calculateRepaymentBreakdownSummary(JudgmentDetails activeJudgment, BigDecimal interest) {
        BigDecimal totalAmount = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getTotalAmount()));
        StringBuilder repaymentBreakdown = new StringBuilder();
        //creates  the text on the page, based on calculated values
        getJudgmentSummaryText(totalAmount, repaymentBreakdown);
        getClaimAmountBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        getClaimInterestBreakdownSummary(interest, repaymentBreakdown);
        repaymentJoBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        return repaymentBreakdown.toString();
    }

    @NotNull
    public static String calculateRepaymentBreakdownSummaryForLRAdmission(JudgmentDetails activeJudgment, BigDecimal interest) {
        BigDecimal totalAmount = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getTotalAmount()));
        StringBuilder repaymentBreakdown = new StringBuilder();

        getJudgmentSummaryTextForLRAdmission(totalAmount, repaymentBreakdown);
        getClaimAmountBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        getClaimInterestBreakdownSummary(interest, repaymentBreakdown);
        repaymentJoBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        return repaymentBreakdown.toString();
    }

    @NotNull
    public static String calculateRepaymentBreakdownSummaryWithoutClaimInterest(JudgmentDetails activeJudgment, boolean isSameJudgmentText) {
        BigDecimal totalAmount = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getTotalAmount()));
        StringBuilder repaymentBreakdown = new StringBuilder();
        if (isSameJudgmentText) {
            getJudgmentSummaryText(totalAmount, repaymentBreakdown);
        } else {
            getJudgmentSummaryTextForLRAdmission(totalAmount, repaymentBreakdown);
        }
        getClaimAmountBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        repaymentJoBreakdownSummary(activeJudgment, totalAmount, repaymentBreakdown);
        return repaymentBreakdown.toString();
    }

    private static void getJudgmentSummaryTextForLRAdmission(BigDecimal totalAmount, StringBuilder repaymentBreakdown) {
        repaymentBreakdown.append("The judgment will order the defendant to pay £").append(totalAmount);
        repaymentBreakdown.append(", including the claim fee, any fixed costs if claimed and interest if applicable, as shown:");
    }

    private static void getJudgmentSummaryText(BigDecimal totalAmount, StringBuilder repaymentBreakdown) {
        repaymentBreakdown.append("The judgment will order the defendant to pay £").append(totalAmount);
        repaymentBreakdown.append(", including the claim fee and interest, if applicable, as shown:");
    }

    private static void getClaimAmountBreakdownSummary(JudgmentDetails activeJudgment, BigDecimal totalAmount, StringBuilder repaymentBreakdown) {
        BigDecimal orderedAmount = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getOrderedAmount()));
        if (null != orderedAmount) {
            repaymentBreakdown.append("\n").append("### Claim amount \n £").append(orderedAmount.setScale(2));
        }
    }

    private static void getClaimInterestBreakdownSummary(BigDecimal interest, StringBuilder repaymentBreakdown) {
        if (interest != null && interest.compareTo(BigDecimal.ZERO) != 0) {
            repaymentBreakdown.append("\n ### Claim interest amount \n").append("£").append(interest.setScale(2));
        }
    }

    private static void repaymentJoBreakdownSummary(JudgmentDetails activeJudgment, BigDecimal totalAmount, StringBuilder repaymentBreakdown) {
        if (null != activeJudgment.getCosts()) {
            BigDecimal costs = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getCosts()));
            if (costs.compareTo(BigDecimal.ZERO) != 0) {
                repaymentBreakdown.append("\n ### Fixed cost amount \n").append("£").append(costs.setScale(2));
            }
        }
        if (null != activeJudgment.getClaimFeeAmount()) {
            BigDecimal claimFeeAmount = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getClaimFeeAmount()));
            if (claimFeeAmount.compareTo(BigDecimal.ZERO) != 0) {
                repaymentBreakdown.append("\n ### Claim fee amount \n").append("£").append(claimFeeAmount.setScale(2));
            }
        }

        repaymentBreakdown.append("\n ## Subtotal \n £").append(totalAmount.setScale(2))
            .append("\n");

        BigDecimal amountAlreadyPaid = ZERO;
        if (null != activeJudgment.getAmountAlreadyPaid()) {
            amountAlreadyPaid = MonetaryConversions.penniesToPounds(new BigDecimal(activeJudgment.getAmountAlreadyPaid()));
            if (amountAlreadyPaid.compareTo(BigDecimal.ZERO) != 0) {
                repaymentBreakdown.append("\n ### Amount already paid \n").append("£").append(amountAlreadyPaid.setScale(
                    2));
            }
        }

        BigDecimal totalStillOwed = (null != activeJudgment.getAmountAlreadyPaid())
            ? totalAmount.subtract(amountAlreadyPaid)
            : totalAmount;
        repaymentBreakdown.append("\n ## Total still owed \n £").append(totalStillOwed.setScale(2));
    }

    public static JudgmentAddress getJudgmentAddress(Address address, RoboticsAddressMapper addressMapper) {

        Address newAddress = new Address();
        newAddress.setAddressLine1(removeWelshCharacters(address.getAddressLine1()));
        newAddress.setAddressLine2(removeWelshCharacters(address.getAddressLine2()));
        newAddress.setAddressLine3(removeWelshCharacters(address.getAddressLine3()));
        newAddress.setPostCode(removeWelshCharacters(address.getPostCode()));
        newAddress.setPostTown(removeWelshCharacters(address.getPostTown()));
        newAddress.setCounty(removeWelshCharacters(address.getCounty()));
        newAddress.setCountry(removeWelshCharacters(address.getCountry()));

        RoboticsAddress roboticsAddress = addressMapper.toRoboticsAddress(newAddress);
        JudgmentAddress judgmentAddress = new JudgmentAddress();
        judgmentAddress.setDefendantAddressLine1(trimDownTo35(roboticsAddress.getAddressLine1()));
        judgmentAddress.setDefendantAddressLine2(trimDownTo35(roboticsAddress.getAddressLine2()));
        judgmentAddress.setDefendantAddressLine3(trimDownTo35(roboticsAddress.getAddressLine3()));
        judgmentAddress.setDefendantAddressLine4(trimDownTo35(roboticsAddress.getAddressLine4()));
        judgmentAddress.setDefendantAddressLine5(trimDownTo35(roboticsAddress.getAddressLine5()));
        judgmentAddress.setDefendantPostCode(roboticsAddress.getPostCode());
        return judgmentAddress;
    }

    public static String removeWelshCharacters(String input) {
        return input != null ? input.replaceAll(REGEX, "") : input;
    }

    private static String trimDownTo35(String input) {
        return input != null && input.length() > 35 ? input.substring(0, 35) : input;
    }

    public static  String formatAddress(JudgmentAddress address) {
        String formattedLine = new StringBuilder()
            .append(formatAddressLine(address.getDefendantAddressLine1()))
            .append(formatAddressLine(address.getDefendantAddressLine2()))
            .append(formatAddressLine(address.getDefendantAddressLine3()))
            .append(formatAddressLine(address.getDefendantAddressLine4()))
            .append(formatAddressLine(address.getDefendantAddressLine5()))
            .toString().trim();
        return formattedLine.length() > 0 ? formattedLine.substring(0, formattedLine.length() - 1) : "";
    }

    public static boolean isJoRequested(CaseData caseData, FeatureToggleService featureToggleService) {
        return featureToggleService.isJudgmentBufferEnabled() && YesOrNo.YES.equals(caseData.getIsJoRequested());
    }

    public static CaseData clearJOCaseData(CaseData caseData) {
        caseData.setActiveJudgment(null);
        caseData.setDefaultJudgementOverallTotal(null);
        caseData.setJoDefendantName1(null);
        caseData.setJoDJCreatedDate(null);
        caseData.setJoIsDisplayInJudgmentTab(null);
        caseData.setJoIsLiveJudgmentExists(null);
        caseData.setJoPaymentPlanSelected(null);
        caseData.setJoRepaymentAmount(null);
        caseData.setJoRepaymentFrequency(null);
        caseData.setJoRepaymentStartDate(null);
        caseData.setJoRepaymentSummaryObject(null);
        caseData.setPartialPayment(null);
        caseData.setPaymentConfirmationDecisionSpec(null);
        caseData.setPaymentTypeSelection(null);
        caseData.setRegistrationTypeRespondentOne(null);
        caseData.setRepaymentDate(null);
        caseData.setRepaymentDue(null);
        caseData.setRepaymentFrequency(null);
        caseData.setRepaymentSuggestion(null);
        caseData.setRepaymentSummaryObject(null);
        caseData.setShowOldDJFixedCostsScreen(null);
        caseData.setJoState(null);
        return caseData;
    }

    private static String formatAddressLine(String line) {
        return line != null ? line + ", " : "";
    }
}
