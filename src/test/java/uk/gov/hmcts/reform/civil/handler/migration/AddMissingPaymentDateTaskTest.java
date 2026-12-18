package uk.gov.hmcts.reform.civil.handler.migration;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.PaymentDateCaseReference;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.RespondToClaimAdmitPartLRspec;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentDetails;
import uk.gov.hmcts.reform.civil.model.judgmentonline.JudgmentPaymentPlan;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponsePartAdmissionPaymentTimeLRspec.BY_SET_DATE;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY;
import static uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentPlanSelection.PAY_IMMEDIATELY;
import static uk.gov.hmcts.reform.civil.model.judgmentonline.PaymentPlanSelection.PAY_BY_DATE;

class AddMissingPaymentDateTaskTest {

    private static final String CASE_REFERENCE = "1754075219733795";
    private static final LocalDate PAYMENT_DATE = LocalDate.of(2027, 1, 31);

    private final AddMissingPaymentDateTask task = new AddMissingPaymentDateTask();

    @Test
    void shouldAddDateToResponseAndActiveJudgment() {
        JudgmentDetails judgment = new JudgmentDetails()
            .setJudgmentId(1)
            .setDefendant1Name("Defendant")
            .setPaymentPlan(new JudgmentPaymentPlan().setType(PAY_BY_DATE));
        CaseData caseData = setDateCase();
        caseData.setActiveJudgment(judgment);

        CaseData result = task.migrateCaseData(caseData, reference("2027-01-31"));

        assertThat(result.getRespondToClaimAdmitPartLRspec().getWhenWillThisAmountBePaid()).isEqualTo(PAYMENT_DATE);
        assertThat(result.getActiveJudgment().getPaymentPlan().getPaymentDeadlineDate()).isEqualTo(PAYMENT_DATE);
        assertThat(result.getActiveJudgment().getPaymentPlan().getType()).isEqualTo(PAY_BY_DATE);
        assertThat(result.getActiveJudgment().getJudgmentId()).isEqualTo(1);
        assertThat(result.getActiveJudgment().getDefendant1Name()).isEqualTo("Defendant");
    }

    @Test
    void shouldAddDateToResponseWhenThereIsNoJudgment() {
        CaseData result = task.migrateCaseData(setDateCase(), reference("2027-01-31"));

        assertThat(result.getRespondToClaimAdmitPartLRspec().getWhenWillThisAmountBePaid()).isEqualTo(PAYMENT_DATE);
        assertThat(result.getActiveJudgment()).isNull();
    }

    @Test
    void shouldNotChangeJudgmentThatIsNotPaidByDate() {
        CaseData caseData = setDateCase();
        caseData.setActiveJudgment(new JudgmentDetails().setPaymentPlan(new JudgmentPaymentPlan().setType(PAY_IMMEDIATELY)));

        CaseData result = task.migrateCaseData(caseData, reference("2027-01-31"));

        assertThat(result.getActiveJudgment().getPaymentPlan().getPaymentDeadlineDate()).isNull();
    }

    @Test
    void shouldAcceptDatesThatAreAlreadyTheSame() {
        CaseData caseData = setDateCase();
        caseData.setRespondToClaimAdmitPartLRspec(new RespondToClaimAdmitPartLRspec(PAYMENT_DATE));
        caseData.setActiveJudgment(new JudgmentDetails()
                                       .setPaymentPlan(new JudgmentPaymentPlan(PAY_BY_DATE, PAYMENT_DATE)));

        CaseData result = task.migrateCaseData(caseData, reference(" 2027-01-31 "));

        assertThat(result.getRespondToClaimAdmitPartLRspec().getWhenWillThisAmountBePaid()).isEqualTo(PAYMENT_DATE);
        assertThat(result.getActiveJudgment().getPaymentPlan().getPaymentDeadlineDate()).isEqualTo(PAYMENT_DATE);
    }

    @Test
    void shouldNotOverwriteDifferentResponseDate() {
        CaseData caseData = setDateCase();
        caseData.setRespondToClaimAdmitPartLRspec(new RespondToClaimAdmitPartLRspec(LocalDate.of(2026, 1, 1)));
        PaymentDateCaseReference reference = reference("2027-01-31");

        assertThatThrownBy(() -> task.migrateCaseData(caseData, reference))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Case 1754075219733795 already has a different response payment date");
        assertThat(caseData.getRespondToClaimAdmitPartLRspec().getWhenWillThisAmountBePaid())
            .isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void shouldNotOverwriteDifferentJudgmentDate() {
        CaseData caseData = setDateCase();
        caseData.setActiveJudgment(new JudgmentDetails()
                                       .setPaymentPlan(new JudgmentPaymentPlan(PAY_BY_DATE, LocalDate.of(2026, 1, 1))));
        PaymentDateCaseReference reference = reference("2027-01-31");

        assertThatThrownBy(() -> task.migrateCaseData(caseData, reference))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Case 1754075219733795 already has a different active judgment payment date");
        assertThat(caseData.getActiveJudgment().getPaymentPlan().getPaymentDeadlineDate())
            .isEqualTo(LocalDate.of(2026, 1, 1));
    }

    @Test
    void shouldRejectCaseThatIsNotPaidBySetDate() {
        CaseData caseData = CaseData.builder().defenceAdmitPartPaymentTimeRouteRequired(IMMEDIATELY).build();
        PaymentDateCaseReference reference = reference("2027-01-31");

        assertThatThrownBy(() -> task.migrateCaseData(caseData, reference))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Case 1754075219733795 is not a pay by set date admission");
        assertThat(caseData.getRespondToClaimAdmitPartLRspec()).isNull();
    }

    @Test
    void shouldRejectMissingPaymentDate() {
        CaseData caseData = setDateCase();
        PaymentDateCaseReference reference = reference(null);

        assertThatThrownBy(() -> task.migrateCaseData(caseData, reference))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Payment date must not be null");
    }

    @Test
    void shouldRejectPaymentDateInAnotherFormat() {
        CaseData caseData = setDateCase();
        PaymentDateCaseReference reference = reference("31.01.2027");

        assertThatThrownBy(() -> task.migrateCaseData(caseData, reference))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Payment date must be in the format yyyy-MM-dd");
    }

    @Test
    void shouldRejectMissingCaseDataOrReference() {
        CaseData caseData = setDateCase();
        PaymentDateCaseReference reference = reference("2027-01-31");
        PaymentDateCaseReference noCaseReference = new PaymentDateCaseReference().setPaymentDate("2027-01-31");

        assertThatThrownBy(() -> task.migrateCaseData(null, reference))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("CaseData must not be null");
        assertThatThrownBy(() -> task.migrateCaseData(caseData, null))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("CaseReference fields must not be null");
        assertThatThrownBy(() -> task.migrateCaseData(caseData, noCaseReference))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("CaseReference fields must not be null");
    }

    @Test
    void shouldReturnTaskMetadata() {
        assertThat(task.getTaskName()).isEqualTo("AddMissingPaymentDateTask");
        assertThat(task.getEventSummary()).isEqualTo("Add missing payment date");
        assertThat(task.getEventDescription())
            .isEqualTo("This task adds the payment date to a pay by set date admission and its judgment when it is missing.");
        assertThat(task.getType()).isEqualTo(PaymentDateCaseReference.class);
    }

    private static CaseData setDateCase() {
        return CaseData.builder().defenceAdmitPartPaymentTimeRouteRequired(BY_SET_DATE).build();
    }

    private static PaymentDateCaseReference reference(String paymentDate) {
        PaymentDateCaseReference reference = new PaymentDateCaseReference().setPaymentDate(paymentDate);
        reference.setCaseReference(CASE_REFERENCE);
        return reference;
    }
}
