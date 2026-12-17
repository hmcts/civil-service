package uk.gov.hmcts.reform.civil.multiparty.service;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimAction;
import uk.gov.hmcts.reform.civil.multiparty.state.HoldMachine.HoldAction;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Replays known journeys through the state model. The first group are journeys the current flow engine supports; the
 * second are journeys it sends offline or cannot express.
 */
class CaseLedgerReplayTest {

    private static final LocalDateTime DAY_0 = LocalDateTime.of(2026, 1, 5, 10, 0);

    private final CaseGraph graph = new CaseGraph(
        1234_5678_9012_3456L, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
        new ArrayList<>(), new ArrayList<>());
    private final CaseLedger ledger = new CaseLedger(graph);

    // --- the whole journey, from the Civil Procedure Rules and the pilot practice directions ---

    @Test
    void unspecifiedClaimIsNotifiedInTwoStepsAndDismissedIfTheDetailsAreLate() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 1, 2);
        ledger.issue(claim.getId(), DAY_0);
        List<ClaimLineEntity> lines = graph.lines(claim.getId());
        ClaimLineEntity first = lines.get(0);
        ClaimLineEntity second = lines.get(1);

        act(first, LineRequest.of(LineAction.NOTIFY_CLAIM, day(30)));
        act(second, LineRequest.of(LineAction.NOTIFY_CLAIM, day(30)));
        assertThat(first.getState()).isEqualTo(LineState.AWAITING_PARTICULARS);
        assertThat(first.getStepDeadline()).isEqualTo(day(30).toLocalDate().plusDays(14).atTime(16, 0));
        assertThat(caseState()).isEqualTo(CaseState.AWAITING_CASE_DETAILS_NOTIFICATION);

        act(first, LineRequest.of(LineAction.SERVE, day(40)));
        assertThat(first.getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        assertThatThrownBy(() -> act(second, LineRequest.of(LineAction.SERVE, day(50))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(second, LineRequest.of(LineAction.DISMISS_NOT_SERVED, day(50)));
        assertThat(second.getOutcome()).isEqualTo(LineOutcome.DISMISSED);
        assertThat(claim.getState()).isEqualTo(ClaimState.PLEADINGS);
    }

    @Test
    void unspecifiedClaimWithNoResponseForSixMonthsIsDismissed() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        act(line, LineRequest.of(LineAction.SERVE, day(10)));

        assertThatThrownBy(() -> act(line, LineRequest.of(LineAction.DISMISS_NO_RESPONSE, day(100))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(line, LineRequest.of(LineAction.DISMISS_NO_RESPONSE, day(10).plusMonths(6).plusDays(1)));
        assertThat(caseState()).isEqualTo(CaseState.CASE_DISMISSED);
    }

    @Test
    void claimCancelledBeforeIssueShowsAsCancelled() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.actOnClaim(claim.getId(), ClaimAction.CANCEL_UNISSUED, false, DAY_0);
        assertThat(caseState()).isEqualTo(CaseState.UNISSUED_CLAIM_CANCELLED);
    }

    @Test
    void defendedClaimGoesThroughDirectionsListingAndARelistedHearingToAFinalOrder() {
        ClaimEntity claim = defended();
        UUID id = claim.getId();

        ledger.actOnClaim(id, ClaimAction.GIVE_DIRECTIONS, false, day(30));
        assertThat(caseState()).isEqualTo(CaseState.CASE_PROGRESSION);
        ledger.actOnClaim(id, ClaimAction.GIVE_DIRECTIONS, false, day(35));
        assertThat(claim.getState()).isEqualTo(ClaimState.PREPARATION);

        ledger.actOnClaim(id, ClaimAction.LIST_HEARING, false, day(40));
        ledger.hearingFeeDue(id, day(60).toLocalDate());
        assertThat(caseState()).isEqualTo(CaseState.HEARING_READINESS);
        ledger.actOnClaim(id, ClaimAction.VACATE_HEARING, false, day(45));
        assertThat(caseState()).isEqualTo(CaseState.CASE_PROGRESSION);

        ledger.actOnClaim(id, ClaimAction.LIST_HEARING, false, day(50));
        ledger.hearingFeeDue(id, day(70).toLocalDate());
        ledger.hearingFeeSettled(id);
        assertThat(caseState()).isEqualTo(CaseState.PREPARE_FOR_HEARING_CONDUCT_HEARING);

        ledger.actOnClaim(id, ClaimAction.HOLD_HEARING, false, day(90));
        assertThat(caseState()).isEqualTo(CaseState.DECISION_OUTCOME);
        ledger.actOnClaim(id, ClaimAction.ORDER_FURTHER_STEPS, false, day(91));
        assertThat(caseState()).isEqualTo(CaseState.CASE_PROGRESSION);

        ledger.actOnClaim(id, ClaimAction.LIST_HEARING, false, day(100));
        ledger.actOnClaim(id, ClaimAction.HOLD_HEARING, false, day(150));
        ledger.actOnClaim(id, ClaimAction.DECIDE, false, day(151));
        assertThat(caseState()).isEqualTo(CaseState.All_FINAL_ORDERS_ISSUED);
    }

    @Test
    void listedClaimIsDismissedOnlyOnceTheHearingFeeIsOverdue() {
        ClaimEntity claim = defended();
        UUID id = claim.getId();
        ledger.actOnClaim(id, ClaimAction.LIST_HEARING, false, day(40));
        ledger.hearingFeeDue(id, day(60).toLocalDate());

        assertThatThrownBy(() -> ledger.actOnClaim(id, ClaimAction.DISMISS_FEE_UNPAID, false, day(59)))
            .isInstanceOf(ActionNotAllowedException.class);
        ledger.actOnClaim(id, ClaimAction.DISMISS_FEE_UNPAID, false, day(61));
        assertThat(caseState()).isEqualTo(CaseState.CASE_DISMISSED);
    }

    @Test
    void smallClaimCanBeDecidedWithoutAHearing() {
        ClaimEntity claim = defended();
        ledger.actOnClaim(claim.getId(), ClaimAction.GIVE_DIRECTIONS, false, day(30));
        ledger.actOnClaim(claim.getId(), ClaimAction.DECIDE, false, day(60));
        assertThat(caseState()).isEqualTo(CaseState.All_FINAL_ORDERS_ISSUED);
    }

    private ClaimEntity defended() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        act(line, LineRequest.of(LineAction.RESPOND, day(10)).responding(ResponseType.FULL_DEFENCE, null));
        act(line, LineRequest.of(LineAction.PROCEED, day(20)));
        return claim;
    }

    // --- journeys the current flow engine supports ---

    @Test
    void specifiedOneVOneFullDefenceGoesToHearing() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        assertThat(line.getResponseDeadline()).isEqualTo(DAY_0.plusDays(28));
        assertThat(caseState()).isEqualTo(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);

        act(line, LineRequest.of(LineAction.RESPOND, day(10)).responding(ResponseType.FULL_DEFENCE, null));
        assertThat(caseState()).isEqualTo(CaseState.AWAITING_APPLICANT_INTENTION);

        act(line, LineRequest.of(LineAction.PROCEED, day(20)));
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
        assertThat(caseState()).isEqualTo(CaseState.JUDICIAL_REFERRAL);

        ledger.actOnClaim(claim.getId(), ClaimAction.LIST_HEARING, false, day(40));
        ledger.actOnClaim(claim.getId(), ClaimAction.HOLD_HEARING, false, day(90));
        ledger.actOnClaim(claim.getId(), ClaimAction.DECIDE, false, day(91));
        assertThat(claim.getState()).isEqualTo(ClaimState.CLOSED);
        assertThat(line.getOutcome()).isEqualTo(LineOutcome.JUDGMENT_AFTER_HEARING);
        assertThat(caseState()).isEqualTo(CaseState.All_FINAL_ORDERS_ISSUED);
    }

    @Test
    void unspecifiedClaimIsServedAcknowledgedExtendedAndDefended() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_SERVICE);
        assertThat(caseState()).isEqualTo(CaseState.CASE_ISSUED);

        act(line, LineRequest.of(LineAction.SERVE, day(30)));
        act(line, LineRequest.of(LineAction.ACKNOWLEDGE_SERVICE, day(35)));
        assertThat(line.getResponseDeadline()).isEqualTo(day(30).plusDays(28));
        act(line, LineRequest.of(LineAction.EXTEND_TIME, day(40)).extendingBy(28));
        assertThat(line.getResponseDeadline()).isEqualTo(day(30).plusDays(56));
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_RESPONSE);

        act(line, LineRequest.of(LineAction.RESPOND, day(80)).responding(ResponseType.FULL_DEFENCE, null));
        act(line, LineRequest.of(LineAction.PROCEED, day(90)));
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
    }

    @Test
    void unservedClaimIsDismissedAfterFourMonths() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);

        assertThatThrownBy(() -> act(line, LineRequest.of(LineAction.SERVE, DAY_0.plusMonths(5))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(line, LineRequest.of(LineAction.DISMISS_NOT_SERVED, DAY_0.plusMonths(5)));
        assertThat(line.getOutcome()).isEqualTo(LineOutcome.DISMISSED);
        assertThat(caseState()).isEqualTo(CaseState.CASE_DISMISSED);
    }

    @Test
    void specifiedFullAdmissionWithAcceptedPlanEndsPaidOrInJudgment() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        act(line, LineRequest.of(LineAction.RESPOND, day(5))
            .responding(ResponseType.FULL_ADMISSION, new BigDecimal("5000")));
        act(line, LineRequest.of(LineAction.ACCEPT, day(10)));
        assertThat(line.getState()).isEqualTo(LineState.SETTLING);

        act(line, LineRequest.of(LineAction.REQUEST_JUDGMENT_ON_ADMISSION, day(60)));
        assertThat(line.getOutcome()).isEqualTo(LineOutcome.JUDGMENT_ON_ADMISSION);
        assertThat(claim.getState()).isEqualTo(ClaimState.CLOSED);
    }

    @Test
    void defaultJudgmentNeedsTheDeadlineToHavePassedAndCanBeSetAside() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);

        assertThatThrownBy(() -> act(line, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(10))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(line, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(29)));
        assertThat(line.getOutcome()).isEqualTo(LineOutcome.DEFAULT_JUDGMENT);
        assertThat(claim.getState()).isEqualTo(ClaimState.CLOSED);

        act(line, LineRequest.of(LineAction.SET_ASIDE_JUDGMENT, day(30)));
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        assertThat(line.getOutcome()).isNull();
        assertThat(claim.getState()).isEqualTo(ClaimState.PLEADINGS);
    }

    @Test
    void unspecifiedDefaultJudgmentDecidesLiabilityAndTheAmountGoesToTheCourt() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        act(line, LineRequest.of(LineAction.SERVE, day(1)));
        act(line, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(20)));

        assertThat(line.getState()).isEqualTo(LineState.IN_CASE_MANAGEMENT);
        assertThat(line.isLiabilityDecided()).isTrue();
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
    }

    @Test
    void stayPausesEveryLineAndLiftingItResumesAtTheSameStep() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);

        ledger.hold(claim.getId(), HoldAction.STAY);
        assertThat(caseState()).isEqualTo(CaseState.CASE_STAYED);
        assertThatThrownBy(() -> act(
            line, LineRequest.of(LineAction.RESPOND, day(5)).responding(ResponseType.FULL_DEFENCE, null)))
            .isInstanceOf(ActionNotAllowedException.class);

        ledger.hold(claim.getId(), HoldAction.LIFT_STAY);
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        act(line, LineRequest.of(LineAction.RESPOND, day(6)).responding(ResponseType.FULL_DEFENCE, null));
    }

    // --- journeys the current flow engine sends offline or cannot express ---

    @Test
    void oneVTwoDivergentResponsesStayOnline() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 2);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity first = graph.lines(claim.getId()).get(0);
        ClaimLineEntity second = graph.lines(claim.getId()).get(1);

        act(first, LineRequest.of(LineAction.RESPOND, day(5)).responding(ResponseType.FULL_DEFENCE, null));
        act(second, LineRequest.of(LineAction.RESPOND, day(7))
            .responding(ResponseType.FULL_ADMISSION, new BigDecimal("900")));

        act(second, LineRequest.of(LineAction.REQUEST_JUDGMENT_ON_ADMISSION, day(9)));
        assertThat(second.getOutcome()).isEqualTo(LineOutcome.JUDGMENT_ON_ADMISSION);
        assertThat(claim.getState()).isEqualTo(ClaimState.PLEADINGS);

        act(first, LineRequest.of(LineAction.PROCEED, day(12)));
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
        assertThat(caseState()).isEqualTo(CaseState.JUDICIAL_REFERRAL);
    }

    @Test
    void caseManagementWaitsForTheLastDefencePeriod() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 2);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity first = graph.lines(claim.getId()).get(0);

        act(first, LineRequest.of(LineAction.RESPOND, day(3)).responding(ResponseType.FULL_DEFENCE, null));
        act(first, LineRequest.of(LineAction.PROCEED, day(5)));
        assertThat(claim.getState()).isEqualTo(ClaimState.PLEADINGS);
        assertThat(caseState()).isEqualTo(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);

        ClaimLineEntity silent = graph.lines(claim.getId()).get(1);
        act(silent, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(29)));
        assertThat(silent.getOutcome()).isEqualTo(LineOutcome.DEFAULT_JUDGMENT);
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
    }

    @Test
    void claimantsWhoHoldAClaimJointlyCannotBeDealtWithApart() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 2, 1);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        UUID first = graph.claimParties(claim.getId(), Capacity.CLAIMANT).getFirst().getPartyId();
        act(line, LineRequest.of(LineAction.RESPOND, day(5)).responding(ResponseType.FULL_DEFENCE, null));

        assertThat(claim.isJointlyHeld()).isTrue();
        assertThatThrownBy(() -> act(line, LineRequest.of(LineAction.PROCEED, day(8)).forClaimants(Set.of(first))))
            .isInstanceOf(ActionNotAllowedException.class)
            .hasMessageContaining("jointly");
        assertThat(graph.lines(claim.getId())).hasSize(1);

        // together they can still decide
        act(line, LineRequest.of(LineAction.PROCEED, day(8)));
        assertThat(line.getState()).isEqualTo(LineState.IN_CASE_MANAGEMENT);
    }

    @Test
    void twoClaimantsDivergeAgainstOneDefendant() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 2, 1);
        claim.setJointlyHeld(false);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity line = onlyLine(claim);
        List<UUID> claimants = graph.claimParties(claim.getId(), Capacity.CLAIMANT).stream()
            .map(cp -> cp.getPartyId()).toList();
        act(line, LineRequest.of(LineAction.RESPOND, day(5)).responding(ResponseType.FULL_DEFENCE, null));

        ClaimLineEntity split = act(
            line, LineRequest.of(LineAction.PROCEED, day(8)).forClaimants(Set.of(claimants.get(0))));

        assertThat(graph.lines(claim.getId())).hasSize(2);
        assertThat(split.getId()).isNotEqualTo(line.getId());
        assertThat(graph.claimantPartyIds(split)).containsExactly(claimants.get(0));
        assertThat(graph.claimantPartyIds(line)).containsExactly(claimants.get(1));
        assertThat(line.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);

        assertThatThrownBy(() -> act(line, LineRequest.of(LineAction.DISCONTINUE, day(9))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(line, LineRequest.of(LineAction.DISCONTINUE, day(9)).withConsent());
        assertThat(line.getOutcome()).isEqualTo(LineOutcome.DISCONTINUED);
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
    }

    @Test
    void fiftyClaimantsAgainstOneDefendantIsOneLineUntilSomeoneDiverges() {
        ClaimEntity claim = claim(ClaimCategory.UNSPEC, 50, 1);
        assertThat(graph.lines(claim.getId())).hasSize(1);
        assertThat(graph.claimantPartyIds(onlyLine(claim))).hasSize(50);
    }

    @Test
    void oneClaimantAgainstTwentyDefendantsEachAtTheirOwnStep() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 20);
        ledger.issue(claim.getId(), DAY_0);
        List<ClaimLineEntity> lines = graph.lines(claim.getId());
        assertThat(lines).hasSize(20);

        IntStream.range(0, 20).forEach(i -> {
            ClaimLineEntity line = lines.get(i);
            ResponseType type = ResponseType.values()[i % 3];
            act(line, LineRequest.of(LineAction.RESPOND, day(5))
                .responding(type, type == ResponseType.FULL_DEFENCE ? null : BigDecimal.TEN));
            if (type == ResponseType.FULL_DEFENCE) {
                act(line, LineRequest.of(LineAction.PROCEED, day(8)));
            } else if (type == ResponseType.FULL_ADMISSION) {
                act(line, LineRequest.of(LineAction.REQUEST_JUDGMENT_ON_ADMISSION, day(8)));
            } else {
                act(line, LineRequest.of(LineAction.ACCEPT, day(8)));
            }
        });

        assertThat(lines).extracting(ClaimLineEntity::getState)
            .containsOnly(LineState.IN_CASE_MANAGEMENT, LineState.ENDED, LineState.SETTLING);
        assertThat(claim.getState()).isEqualTo(ClaimState.PLEADINGS);
        lines.stream().filter(l -> l.getState() == LineState.SETTLING)
            .forEach(l -> act(l, LineRequest.of(LineAction.RECORD_PAID, day(20))));
        assertThat(claim.getState()).isEqualTo(ClaimState.DIRECTIONS);
    }

    @Test
    void counterclaimAndChainOfAdditionalClaimsEachRunTheirOwnCourse() {
        UUID homeowner = party("Homeowner");
        UUID architect = party("Architect");
        UUID builder = party("Builder");
        UUID supplier = party("Brick supplier");
        ClaimEntity main = ledger.addClaim(ClaimKind.ORIGINAL, ClaimCategory.UNSPEC, null, "Defective extension",
                                           null, List.of(homeowner), List.of(architect));
        ledger.issue(main.getId(), DAY_0);
        ClaimEntity counter = ledger.addClaim(ClaimKind.COUNTERCLAIM, ClaimCategory.SPEC, main.getId(),
                                              "Unpaid fees", new BigDecimal("12000"),
                                              List.of(architect), List.of(homeowner));
        ClaimEntity second = ledger.addClaim(ClaimKind.ADDITIONAL, ClaimCategory.UNSPEC, main.getId(),
                                             "Contribution", null, List.of(architect), List.of(builder));
        ClaimEntity third = ledger.addClaim(ClaimKind.ADDITIONAL, ClaimCategory.UNSPEC, second.getId(),
                                            "Defective bricks", null, List.of(builder), List.of(supplier));
        List.of(counter, second, third).forEach(c -> ledger.issue(c.getId(), day(20)));

        act(onlyLine(counter), LineRequest.of(LineAction.RESPOND, day(25))
            .responding(ResponseType.FULL_ADMISSION, new BigDecimal("12000")));
        act(onlyLine(counter), LineRequest.of(LineAction.REQUEST_JUDGMENT_ON_ADMISSION, day(26)));

        assertThat(counter.getState()).isEqualTo(ClaimState.CLOSED);
        assertThat(main.getState()).isEqualTo(ClaimState.PLEADINGS);
        assertThat(onlyLine(third).getState()).isEqualTo(LineState.AWAITING_SERVICE);
        assertThat(third.getOriginClaimId()).isEqualTo(second.getId());
        assertThat(caseState()).isEqualTo(CaseState.CASE_ISSUED);
    }

    @Test
    void breathingSpaceForOneDefendantLeavesTheOtherLineMoving() {
        ClaimEntity claim = claim(ClaimCategory.SPEC, 1, 2);
        ledger.issue(claim.getId(), DAY_0);
        ClaimLineEntity inBreathingSpace = graph.lines(claim.getId()).get(0);
        ClaimLineEntity other = graph.lines(claim.getId()).get(1);

        ledger.holdLine(inBreathingSpace.getId(), HoldAction.ENTER_BREATHING_SPACE);

        assertThatThrownBy(() -> act(
            inBreathingSpace, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(30))))
            .isInstanceOf(ActionNotAllowedException.class);
        act(other, LineRequest.of(LineAction.REQUEST_DEFAULT_JUDGMENT, day(30)));
        assertThat(other.getOutcome()).isEqualTo(LineOutcome.DEFAULT_JUDGMENT);
    }

    private ClaimLineEntity act(ClaimLineEntity line, LineRequest request) {
        return ledger.act(line.getId(), request);
    }

    private ClaimEntity claim(ClaimCategory category, int claimants, int defendants) {
        return ledger.addClaim(
            ClaimKind.ORIGINAL, category, null, "Claim", new BigDecimal("1000"),
            IntStream.rangeClosed(1, claimants).mapToObj(i -> party("Claimant " + i)).toList(),
            IntStream.rangeClosed(1, defendants).mapToObj(i -> party("Defendant " + i)).toList());
    }

    private UUID party(String name) {
        PartyEntity party = PartyEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference()).kind(PartyKind.values()[0]).name(name)
            .build();
        graph.parties().add(party);
        return party.getId();
    }

    private ClaimLineEntity onlyLine(ClaimEntity claim) {
        return graph.lines(claim.getId()).getFirst();
    }

    private CaseState caseState() {
        return CaseStateDeriver.derive(graph).orElseThrow();
    }

    private static LocalDateTime day(int n) {
        return DAY_0.plusDays(n);
    }
}
