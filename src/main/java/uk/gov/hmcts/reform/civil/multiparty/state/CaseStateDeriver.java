package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Derives the single CCD case state from the claim and position states. Work allocation, search and the scheduled
 * jobs read the CCD state, so it must stay meaningful to them; it no longer decides what anyone can do, which comes
 * from the positions.
 *
 * <p>The rule, in order:
 * <ol>
 *   <li>An offline case is {@code PROCEEDS_IN_HERITAGE_SYSTEM}.</li>
 *   <li>The driving claims are the original claims still going. If none is, the Part 20 claims still going drive the
 *       case (a Part 20 claim is a claim in its own right, CPR 20.3(1)). If nothing is going, the state is terminal
 *       and follows the outcome of the original claims.</li>
 *   <li>If every driving claim is stayed, the case is {@code CASE_STAYED}.</li>
 *   <li>Otherwise the case takes the <em>least advanced</em> step found on any driving claim or any defendant on it.
 *       Least advanced keeps the case in the queues and jobs that look for outstanding responses while anyone still
 *       owes one; a claimant who can already decide on another defendant's response is shown that by the position,
 *       not by the case state.</li>
 *   <li>Case management maps to {@code JUDICIAL_REFERRAL}, its entry state. The case progression states after it are
 *       moved by the existing case progression events, so a case already past {@code JUDICIAL_REFERRAL} keeps its
 *       current state.</li>
 * </ol>
 */
public final class CaseStateDeriver {

    /** States the case progression events own once case management has started. */
    private static final Set<CaseState> CASE_PROGRESSION = EnumSet.of(
        CaseState.JUDICIAL_REFERRAL, CaseState.CASE_PROGRESSION, CaseState.HEARING_READINESS,
        CaseState.PREPARE_FOR_HEARING_CONDUCT_HEARING, CaseState.DECISION_OUTCOME);

    /** The order of the steps in derive(), earliest first. */
    private static final List<CaseState> ORDER = List.of(
        CaseState.PENDING_CASE_ISSUED, CaseState.CASE_ISSUED, CaseState.AWAITING_CASE_DETAILS_NOTIFICATION,
        CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT, CaseState.AWAITING_APPLICANT_INTENTION,
        CaseState.IN_MEDIATION, CaseState.JUDICIAL_REFERRAL);

    private CaseStateDeriver() {
    }

    public static CaseState derive(CaseParticipation c, CaseState current) {
        if (c.caseRecord().isOffline()) {
            return CaseState.PROCEEDS_IN_HERITAGE_SYSTEM;
        }
        List<ClaimEntity> driving = active(c.mainClaims());
        if (driving.isEmpty()) {
            driving = active(c.claims());
        }
        if (driving.isEmpty()) {
            return terminal(c);
        }
        if (driving.stream().allMatch(ClaimEntity::isStayed)) {
            return CaseState.CASE_STAYED;
        }
        CaseState least = driving.stream()
            .filter(claim -> !claim.isStayed())
            .map(claim -> step(c, claim))
            .min(CaseStateDeriver::compareSteps)
            .orElseThrow();
        if (least == CaseState.JUDICIAL_REFERRAL && current != null && CASE_PROGRESSION.contains(current)) {
            return current;
        }
        return least;
    }

    private static CaseState step(CaseParticipation c, ClaimEntity claim) {
        switch (claim.getState()) {
            case PENDING_ISSUE:
                return CaseState.PENDING_CASE_ISSUED;
            case IN_MEDIATION:
                return CaseState.IN_MEDIATION;
            case CASE_MANAGEMENT:
                return CaseState.JUDICIAL_REFERRAL;
            default:
                break;
        }
        Set<PositionState> states = c.positionsOn(claim.getId()).stream()
            .filter(ClaimPartyEntity::isDefendant)
            .map(ClaimPartyEntity::getState)
            .collect(Collectors.toSet());
        if (states.contains(PositionState.NOT_SERVED)) {
            return CaseState.CASE_ISSUED;
        }
        if (states.contains(PositionState.AWAITING_PARTICULARS)) {
            return CaseState.AWAITING_CASE_DETAILS_NOTIFICATION;
        }
        if (states.contains(PositionState.AWAITING_RESPONSE)) {
            return CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT;
        }
        if (states.contains(PositionState.AWAITING_CLAIMANT_DECISION)) {
            return CaseState.AWAITING_APPLICANT_INTENTION;
        }
        return CaseState.JUDICIAL_REFERRAL;
    }

    private static int compareSteps(CaseState a, CaseState b) {
        return Integer.compare(ORDER.indexOf(a), ORDER.indexOf(b));
    }

    private static CaseState terminal(CaseParticipation c) {
        Set<Outcome> outcomes = c.mainClaims().stream().map(ClaimEntity::getOutcome).collect(Collectors.toSet());
        if (outcomes.size() == 1) {
            Outcome outcome = outcomes.iterator().next();
            if (outcome == Outcome.SETTLED) {
                return CaseState.CASE_SETTLED;
            }
            if (outcome == Outcome.DISCONTINUED) {
                return CaseState.CASE_DISCONTINUED;
            }
            if (outcome == Outcome.DISMISSED || outcome == Outcome.CLAIM_FORM_EXPIRED) {
                return CaseState.CASE_DISMISSED;
            }
        }
        return CaseState.CLOSED;
    }

    private static List<ClaimEntity> active(List<ClaimEntity> claims) {
        return claims.stream().filter(claim -> claim.getState() != ClaimState.ENDED).toList();
    }
}
