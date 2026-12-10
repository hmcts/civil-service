package uk.gov.hmcts.reform.civil.cftlib;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole journey of {@link UnspecFastTrackJourney}, with the work allocation task each stage leaves for the
 * next user.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UnspecFastTrackJourneyTest extends UnspecFastTrackJourney {

    @Test
    @Order(1)
    void defendedClaimWaitsForAJudgesDirections() {
        long reference = journeyCaseAt(Checkpoint.JUDICIAL_REFERRAL);

        assertThat(caseEvents(reference)).containsSubsequence(
            "CREATE_CLAIM", "CREATE_CLAIM_AFTER_PAYMENT", "NOTIFY_DEFENDANT_OF_CLAIM",
            "NOTIFY_DEFENDANT_OF_CLAIM_DETAILS", "DEFENDANT_RESPONSE", "CLAIMANT_RESPONSE", "JUDICIAL_REFERRAL");
        awaitTask(reference, "FastTrackDirections JUDICIAL UNASSIGNED");
    }

    @Test
    @Order(2)
    void judgesDirectionsLeaveTheHearingToBeListed() {
        long reference = journeyCaseAt(Checkpoint.CASE_PROGRESSION);

        awaitTask(reference, "ScheduleHMCHearing ADMIN UNASSIGNED");
    }

    @Test
    @Order(3)
    void hearingNoticeAndItsFeeReadyTheCaseForTheHearing() {
        long reference = journeyCaseAt(Checkpoint.PREPARE_FOR_HEARING);

        assertThat(caseEvents(reference)).containsSubsequence(
            "EVIDENCE_UPLOAD_APPLICANT", "EVIDENCE_UPLOAD_RESPONDENT", "HEARING_SCHEDULED", "HEARING_FEE_PAID");
    }

    @Test
    @Order(4)
    void judgesOrderAfterTheHearingIsReviewedByAnAdmin() {
        long reference = journeyCaseAt(Checkpoint.ORDER_MADE);

        awaitTask(reference, "reviewOrder ADMIN UNASSIGNED");
    }
}
