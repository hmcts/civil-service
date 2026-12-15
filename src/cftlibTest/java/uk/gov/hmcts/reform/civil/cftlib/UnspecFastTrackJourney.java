package uk.gov.hmcts.reform.civil.cftlib;

import uk.gov.hmcts.reform.civil.cftlib.support.JourneyAnswers;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.documentmanagement.model.PDF;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;

/**
 * An unspecified, fast track claim between one claimant and one defendant, both represented, which the defendant
 * defends in full: from the claim, through the judge's directions and the hearing notice, to the judge's order.
 *
 * <p>The journey runs once for all the tests in a run, each event submitted through CCD by the user who would submit
 * it, with the answers in src/cftlibTest/resources/journeys/unspec-fast-1v1. It stops at each {@link Checkpoint} to
 * keep a copy of the case, and goes on only as far as a test asks. A test that starts from a checkpoint takes its
 * own copy with {@link #copyAt}, so the tests don't share a case.
 */
abstract class UnspecFastTrackJourney extends CivilJourneyTest {

    private static final String CIVIL = "CIVIL";

    /**
     * The points of the journey a test can start from, in order.
     */
    enum Checkpoint {
        /** The claimant has decided to proceed, and the claim waits for a judge's directions. */
        JUDICIAL_REFERRAL,
        /** The judge has given standard directions for a fast track trial. */
        CASE_PROGRESSION,
        /** The hearing notice is out, its fee paid, and both sides have uploaded evidence. */
        PREPARE_FOR_HEARING,
        /** The judge has made an order after the hearing. */
        ORDER_MADE
    }

    private static final Map<Checkpoint, Long> COPIES = new EnumMap<>(Checkpoint.class);
    private static long journeyCase;
    private static JourneyAnswers answers;

    /**
     * The journey's own case, taken as far as a checkpoint. Tests must not submit events on it.
     */
    protected long journeyCaseAt(Checkpoint checkpoint) {
        synchronized (COPIES) {
            for (Checkpoint next : Checkpoint.values()) {
                if (next.compareTo(checkpoint) <= 0 && !COPIES.containsKey(next)) {
                    reach(next);
                    COPIES.put(next, copies().copy(journeyCase));
                }
            }
            return journeyCase;
        }
    }

    /**
     * A new copy of the case as it was at a checkpoint, for a test to submit events on.
     */
    protected long copyAt(Checkpoint checkpoint) {
        journeyCaseAt(checkpoint);
        return copies().copy(COPIES.get(checkpoint));
    }

    /**
     * The answers the journey's users give, for a test that submits one of its events on a copy.
     */
    protected JourneyAnswers answers() {
        synchronized (COPIES) {
            if (answers == null) {
                var claimant = user(CLAIMANT_SOLICITOR);
                var document = documentManagementService.uploadDocument(
                    claimant.authorisation(),
                    new PDF("TestFile.pdf", "%PDF-1.4 cftlib".getBytes(StandardCharsets.UTF_8),
                            DocumentType.SEALED_CLAIM));
                answers = new JourneyAnswers("unspec-fast-1v1", document.getDocumentLink().getDocumentUrl());
            }
            return answers;
        }
    }

    private void reach(Checkpoint checkpoint) {
        var claimant = user(CLAIMANT_SOLICITOR);
        var defendant = user(DEFENDANT_SOLICITOR);
        var judge = user(JUDGE);
        var admin = user(HEARING_CENTRE_ADMIN);
        switch (checkpoint) {
            case JUDICIAL_REFERRAL -> {
                journeyCase = ccd().create(claimant, CIVIL, "CREATE_CLAIM", answers().to("CREATE_CLAIM"));
                awaitFinished(journeyCase, "CREATE_SERVICE_REQUEST_CLAIM", "PENDING_CASE_ISSUED");
                // The payment service tells this service the issue fee is paid.
                callCivilService("PUT", "/service-request-update-claim-issued", null, "payment_app", """
                    {
                      "service_request_reference": "1324646546456",
                      "ccd_case_number": %d,
                      "service_request_amount": "167.00",
                      "service_request_status": "paid",
                      "payment": {"payment_amount": 167.0, "payment_reference": "13213223",
                                  "payment_method": "by account", "case_reference": "example of case ref"}
                    }
                    """.formatted(journeyCase));
                awaitFinished(journeyCase, "CREATE_CLAIM_AFTER_PAYMENT", "CASE_ISSUED");
                ccd().submit(claimant, CIVIL, journeyCase, "ADD_OR_AMEND_CLAIM_DOCUMENTS",
                             answers().to("ADD_OR_AMEND_CLAIM_DOCUMENTS"));
                // With one defendant there is nothing to choose: ExUI goes straight to the confirmation.
                ccd().submit(claimant, CIVIL, journeyCase, "NOTIFY_DEFENDANT_OF_CLAIM", Map.of());
                awaitFinished(journeyCase, "NOTIFY_DEFENDANT_OF_CLAIM", "AWAITING_CASE_DETAILS_NOTIFICATION");
                // The defendant's solicitor takes the case on, which in an environment is done in ExUI's
                // unassigned cases.
                callCivilService("POST", "/testing-support/assign-case/" + journeyCase + "/RESPONDENTSOLICITORONE",
                                 defendant.authorisation(), "civil_service", null);
                ccd().submit(claimant, CIVIL, journeyCase, "NOTIFY_DEFENDANT_OF_CLAIM_DETAILS", Map.of());
                awaitFinished(journeyCase, "NOTIFY_DEFENDANT_OF_CLAIM_DETAILS", "AWAITING_RESPONDENT_ACKNOWLEDGEMENT");
                ccd().submit(defendant, CIVIL, journeyCase, "DEFENDANT_RESPONSE",
                             answers().to("DEFENDANT_RESPONSE"));
                awaitFinished(journeyCase, "DEFENDANT_RESPONSE", "AWAITING_APPLICANT_INTENTION");
                ccd().submit(claimant, CIVIL, journeyCase, "CLAIMANT_RESPONSE", answers().to("CLAIMANT_RESPONSE"));
                awaitFinished(journeyCase, "CLAIMANT_RESPONSE", "JUDICIAL_REFERRAL");
            }
            case CASE_PROGRESSION -> {
                ccd().submit(judge, CIVIL, journeyCase, "CREATE_SDO", answers().to("CREATE_SDO"));
                awaitFinished(journeyCase, "CREATE_SDO", "CASE_PROGRESSION");
            }
            case PREPARE_FOR_HEARING -> {
                ccd().submit(claimant, CIVIL, journeyCase, "EVIDENCE_UPLOAD_APPLICANT",
                             answers().to("EVIDENCE_UPLOAD_APPLICANT"));
                awaitFinished(journeyCase, "EVIDENCE_UPLOADED", "CASE_PROGRESSION");
                ccd().submit(defendant, CIVIL, journeyCase, "EVIDENCE_UPLOAD_RESPONDENT",
                             answers().to("EVIDENCE_UPLOAD_RESPONDENT"));
                awaitFinished(journeyCase, "EVIDENCE_UPLOADED", "CASE_PROGRESSION");
                ccd().submit(admin, CIVIL, journeyCase, "HEARING_SCHEDULED", answers().to("HEARING_SCHEDULED"));
                awaitFinished(journeyCase, "HEARING_SCHEDULED", "HEARING_READINESS");
                // The hearing fee is paid, which a scheduler notices in an environment.
                callCivilService("GET", "/testing-support/" + journeyCase + "/trigger-hearing-fee-paid",
                                 claimant.authorisation(), "civil_service", null);
                awaitFinished(journeyCase, "HEARING_SCHEDULED", "PREPARE_FOR_HEARING_CONDUCT_HEARING");
            }
            case ORDER_MADE -> {
                ccd().submit(judge, CIVIL, journeyCase, "GENERATE_DIRECTIONS_ORDER",
                             answers().to("GENERATE_DIRECTIONS_ORDER"));
                awaitFinished(journeyCase, "GENERATE_ORDER_NOTIFICATION", "PREPARE_FOR_HEARING_CONDUCT_HEARING");
            }
            default -> throw new IllegalStateException("No journey to " + checkpoint);
        }
    }
}
