package uk.gov.hmcts.reform.civil.handler.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.PaymentDateCaseReference;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.RespondToClaimAdmitPartLRspec;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentDetails;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentPaymentPlan;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Optional;

import static uk.gov.hmcts.reform.civil.enums.RespondentResponsePartAdmissionPaymentTimeLRspec.BY_SET_DATE;
import static uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentPlanSelection.PAY_BY_DATE;

/**
 * Adds the payment date to a defendant's "pay by a set date" admission when it was never saved.
 *
 * <p>The date is set on the defendant's response and, for a judgment to be paid by a date, on the
 * active judgment. A date that is already on the case is never overwritten: a different date stops
 * the migration for that case, so it can be checked by hand.</p>
 */
@Slf4j
@Component
public class AddMissingPaymentDateTask extends MigrationTask<PaymentDateCaseReference> {

    public AddMissingPaymentDateTask() {
        super(PaymentDateCaseReference.class);
    }

    @Override
    protected CaseData migrateCaseData(CaseData caseData, PaymentDateCaseReference caseReference) {
        LocalDate paymentDate = validatedPaymentDate(caseData, caseReference);

        if (caseData.getDefenceAdmitPartPaymentTimeRouteRequired() != BY_SET_DATE) {
            throw new IllegalStateException("Case " + caseReference.getCaseReference()
                                                + " is not a pay by set date admission");
        }

        LocalDate responseDate = Optional.ofNullable(caseData.getRespondToClaimAdmitPartLRspec())
            .map(RespondToClaimAdmitPartLRspec::getWhenWillThisAmountBePaid)
            .orElse(null);
        checkNotDifferent(responseDate, paymentDate, "response", caseReference);
        if (responseDate == null) {
            caseData.setRespondToClaimAdmitPartLRspec(new RespondToClaimAdmitPartLRspec(paymentDate));
        }

        JudgmentPaymentPlan judgmentPlan = Optional.ofNullable(caseData.getActiveJudgment())
            .map(JudgmentDetails::getPaymentPlan)
            .filter(plan -> plan.getType() == PAY_BY_DATE)
            .orElse(null);
        if (judgmentPlan != null) {
            checkNotDifferent(judgmentPlan.getPaymentDeadlineDate(), paymentDate, "active judgment", caseReference);
            judgmentPlan.setPaymentDeadlineDate(paymentDate);
        }

        log.info("Added payment date to case {} (response: {}, active judgment: {})",
                 caseReference.getCaseReference(), responseDate == null, judgmentPlan != null);
        return caseData;
    }

    private static LocalDate validatedPaymentDate(CaseData caseData, PaymentDateCaseReference caseReference) {
        if (caseData == null) {
            throw new IllegalArgumentException("CaseData must not be null");
        }
        if (caseReference == null || caseReference.getCaseReference() == null) {
            throw new IllegalArgumentException("CaseReference fields must not be null");
        }
        if (caseReference.getPaymentDate() == null) {
            throw new IllegalArgumentException("Payment date must not be null");
        }
        try {
            return LocalDate.parse(caseReference.getPaymentDate().trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Payment date must be in the format yyyy-MM-dd", e);
        }
    }

    private static void checkNotDifferent(LocalDate existing, LocalDate paymentDate, String where,
                                          PaymentDateCaseReference caseReference) {
        if (existing != null && !existing.equals(paymentDate)) {
            throw new IllegalStateException("Case " + caseReference.getCaseReference() + " already has a different "
                                                + where + " payment date");
        }
    }

    @Override
    protected String getEventDescription() {
        return "This task adds the payment date to a pay by set date admission and its judgment when it is missing.";
    }

    @Override
    protected String getEventSummary() {
        return "Add missing payment date";
    }

    @Override
    protected String getTaskName() {
        return "AddMissingPaymentDateTask";
    }
}
