package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Works out the one CCD state a case shows from its claims and lines. Work allocation, search and the scheduled jobs
 * read that state, so it has to stay meaningful when lines are at different steps.
 *
 * <p>The rule: the case follows its leading claim, which is the earliest claim still open (the claim the case was
 * issued with, until it closes). While that claim is in pleadings the case shows the step of its least advanced open
 * line, because that is the next thing someone has to do. A hold on the leading claim shows in place of its step.
 */
public final class CaseStateDeriver {

    private static final List<LineState> PLEADING_ORDER = List.of(
        LineState.AWAITING_SERVICE, LineState.AWAITING_PARTICULARS, LineState.AWAITING_RESPONSE,
        LineState.AWAITING_CLAIMANT, LineState.SETTLING,
        LineState.IN_CASE_MANAGEMENT);

    private CaseStateDeriver() {
    }

    public static Optional<CaseState> derive(CaseGraph graph) {
        if (graph.claims().isEmpty()) {
            return Optional.empty();
        }
        ClaimEntity leading = graph.claimsInOrder().stream()
            .filter(c -> c.getState() != ClaimState.CLOSED)
            .findFirst()
            .orElse(graph.claimsInOrder().getFirst());
        List<ClaimLineEntity> lines = graph.lines(leading.getId());

        if (leading.getHold() == Hold.OFFLINE) {
            return Optional.of(CaseState.PROCEEDS_IN_HERITAGE_SYSTEM);
        }
        if (leading.getHold() == Hold.STAYED) {
            return Optional.of(CaseState.CASE_STAYED);
        }
        return Optional.of(switch (leading.getState()) {
            case PENDING_ISSUE -> CaseState.PENDING_CASE_ISSUED;
            case PLEADINGS -> duringPleadings(lines);
            case MEDIATION -> CaseState.IN_MEDIATION;
            case DIRECTIONS -> CaseState.JUDICIAL_REFERRAL;
            case PREPARATION -> CaseState.CASE_PROGRESSION;
            case LISTED -> leading.isHearingFeePaid()
                ? CaseState.PREPARE_FOR_HEARING_CONDUCT_HEARING : CaseState.HEARING_READINESS;
            case DECISION -> CaseState.DECISION_OUTCOME;
            case CLOSED -> leading.getIssuedOn() == null ? CaseState.UNISSUED_CLAIM_CANCELLED : whenClosed(lines);
        });
    }

    private static CaseState duringPleadings(List<ClaimLineEntity> lines) {
        LineState leastAdvanced = lines.stream()
            .map(ClaimLineEntity::getState)
            .filter(PLEADING_ORDER::contains)
            .min(Comparator.comparingInt(PLEADING_ORDER::indexOf))
            .orElse(LineState.ENDED);
        return switch (leastAdvanced) {
            case AWAITING_SERVICE -> CaseState.CASE_ISSUED;
            case AWAITING_PARTICULARS -> CaseState.AWAITING_CASE_DETAILS_NOTIFICATION;
            case AWAITING_RESPONSE -> CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT;
            case AWAITING_CLAIMANT, SETTLING -> CaseState.AWAITING_APPLICANT_INTENTION;
            case IN_CASE_MANAGEMENT -> CaseState.JUDICIAL_REFERRAL;
            case ENDED -> whenClosed(lines);
        };
    }

    /** A closed claim shows how it ended; when its lines ended differently, a judgment outranks the rest. */
    private static CaseState whenClosed(List<ClaimLineEntity> lines) {
        List<LineOutcome> outcomes = lines.stream().map(ClaimLineEntity::getOutcome).toList();
        if (outcomes.stream().anyMatch(o -> o == LineOutcome.DEFAULT_JUDGMENT
            || o == LineOutcome.JUDGMENT_ON_ADMISSION || o == LineOutcome.JUDGMENT_AFTER_HEARING)) {
            return CaseState.All_FINAL_ORDERS_ISSUED;
        }
        if (outcomes.contains(LineOutcome.SETTLED)) {
            return CaseState.CASE_SETTLED;
        }
        if (outcomes.contains(LineOutcome.DISCONTINUED)) {
            return CaseState.CASE_DISCONTINUED;
        }
        if (outcomes.contains(LineOutcome.DISMISSED) || outcomes.contains(LineOutcome.STRUCK_OUT)) {
            return CaseState.CASE_DISMISSED;
        }
        return CaseState.CLOSED;
    }
}
