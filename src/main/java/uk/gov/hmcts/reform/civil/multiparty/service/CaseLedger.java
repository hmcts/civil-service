package uk.gov.hmcts.reform.civil.multiparty.service;

import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineClaimantEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimAction;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimContext;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimStateMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimTransition;
import uk.gov.hmcts.reform.civil.multiparty.state.HoldMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.state.LineContext;
import uk.gov.hmcts.reform.civil.multiparty.state.LineStateMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.LineTransition;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Applies what people do to the claims and lines of one case, held in memory. It has no database of its own, so a
 * journey can be replayed in a plain unit test; the service loads a case, applies a change here and saves the rows.
 *
 * <p>The lists of the graph it is given must be modifiable: new claims, claim parties and lines are added to them.
 */
public class CaseLedger {

    /** CPR 7.5(1): the claim form is served within four months of issue. */
    static final int SERVICE_MONTHS = 4;
    /** CPR 15.4(1)(a): a defence is due 14 days after service of the particulars. */
    static final int RESPONSE_DAYS = 14;
    /** PD 51ZB para 3.9: the details follow by 4pm on the 14th day after the claim was notified. */
    static final int DETAILS_DAYS = 14;
    /** PD 51R para 5.1(1): a specified claim made online is answered within 28 days of issue. */
    static final int RESPONSE_DAYS_SPEC = 28;
    /** CPR 15.4(1)(b): 28 days after service where service was acknowledged. */
    static final int RESPONSE_DAYS_ACKNOWLEDGED = 28;
    /** CPR 15.5: the parties may agree up to 28 more days. */
    static final int MAX_EXTENSION_DAYS = 28;
    /** The claimant's time to answer a response, as civil-service sets applicant1ResponseDeadline today. */
    static final int CLAIMANT_DAYS = 28;

    private final CaseGraph graph;

    public CaseLedger(CaseGraph graph) {
        this.graph = graph;
    }

    public CaseGraph graph() {
        return graph;
    }

    /**
     * What to do to a line, and for which of its claimants. Leaving the claimants empty means all of them; naming
     * only some splits the line, so the rest stay where they were.
     */
    public record LineRequest(
        LineAction action,
        Set<UUID> claimantPartyIds,
        ResponseType responseType,
        BigDecimal amountAdmitted,
        int extensionDays,
        boolean otherClaimantsConsent,
        LineOutcome outcomeOnConclusion,
        LocalDateTime now
    ) {

        public static LineRequest of(LineAction action, LocalDateTime now) {
            return new LineRequest(action, Set.of(), null, null, 0, false, null, now);
        }

        public LineRequest forClaimants(Set<UUID> partyIds) {
            return new LineRequest(action, partyIds, responseType, amountAdmitted, extensionDays,
                                   otherClaimantsConsent, outcomeOnConclusion, now);
        }

        public LineRequest responding(ResponseType type, BigDecimal admitted) {
            return new LineRequest(action, claimantPartyIds, type, admitted, extensionDays,
                                   otherClaimantsConsent, outcomeOnConclusion, now);
        }

        public LineRequest extendingBy(int days) {
            return new LineRequest(action, claimantPartyIds, responseType, amountAdmitted, days,
                                   otherClaimantsConsent, outcomeOnConclusion, now);
        }

        public LineRequest withConsent() {
            return new LineRequest(action, claimantPartyIds, responseType, amountAdmitted, extensionDays,
                                   true, outcomeOnConclusion, now);
        }

        public LineRequest concluding(LineOutcome outcome) {
            return new LineRequest(action, claimantPartyIds, responseType, amountAdmitted, extensionDays,
                                   otherClaimantsConsent, outcome, now);
        }
    }

    /**
     * Adds a claim with one line per defendant, each against every claimant. A specified claim is served when it is
     * issued, so its lines start with the defendant's time to respond running; an unspecified claim has to be served.
     */
    public ClaimEntity addClaim(ClaimKind kind, ClaimCategory category, UUID originClaimId, String summary,
                                BigDecimal amount, List<UUID> claimantPartyIds, List<UUID> defendantPartyIds) {
        ClaimEntity claim = ClaimEntity.builder()
            .id(UUID.randomUUID())
            .caseReference(graph.caseReference())
            .sequence(graph.claims().size() + 1)
            .kind(kind)
            .category(category)
            .originClaimId(originClaimId)
            .state(ClaimState.PENDING_ISSUE)
            .hold(Hold.NONE)
            .summary(summary)
            .amount(amount)
            .build();
        graph.claims().add(claim);
        List<ClaimPartyEntity> claimants = link(claim, claimantPartyIds, Capacity.CLAIMANT);
        List<ClaimPartyEntity> defendants = link(claim, defendantPartyIds, Capacity.DEFENDANT);
        for (ClaimPartyEntity defendant : defendants) {
            ClaimLineEntity line = ClaimLineEntity.builder()
                .id(UUID.randomUUID())
                .caseReference(graph.caseReference())
                .claimId(claim.getId())
                .defendantClaimPartyId(defendant.getId())
                .state(LineState.AWAITING_SERVICE)
                .hold(Hold.NONE)
                .build();
            graph.lines().add(line);
            claimants.forEach(claimant -> graph.lineClaimants().add(pair(line, claimant.getId())));
        }
        return claim;
    }

    /** Issues a claim: CPR 7.2. */
    public void issue(UUID claimId, LocalDateTime now) {
        ClaimEntity claim = claim(claimId);
        ClaimTransition transition = ClaimStateMachine
            .find(claimContext(claim, now).toBuilder().feePaid(true).build(), ClaimAction.ISSUE)
            .orElseThrow(() -> new ActionNotAllowedException("The claim cannot be issued from " + claim.getState()));
        claim.setState(transition.target().apply(claimContext(claim, now)));
        claim.setIssuedOn(now.toLocalDate());
        for (ClaimLineEntity line : graph.lines(claimId)) {
            if (claim.getCategory() == ClaimCategory.SPEC) {
                served(line, now);
                line.setResponseDeadline(now.plusDays(RESPONSE_DAYS_SPEC));
            } else {
                // Before midnight on the calendar day four months after issue.
                line.setStepDeadline(now.toLocalDate().plusMonths(SERVICE_MONTHS).atTime(23, 59, 59));
            }
        }
    }

    /** Does something to a line, for all or some of its claimants, and lets the claim follow. */
    public ClaimLineEntity act(UUID lineId, LineRequest request) {
        ClaimLineEntity line = graph.line(lineId)
            .orElseThrow(() -> new IllegalArgumentException("No line " + lineId));
        ClaimEntity claim = claim(line.getClaimId());
        LineContext context = lineContext(claim, line, request);
        LineTransition transition = LineStateMachine.find(context, request.action())
            .orElseThrow(() -> new ActionNotAllowedException(
                request.action() + " is not allowed on a line that is " + line.getState()
                    + (context.held() ? " and held" : "")));

        ClaimLineEntity target = splitIfOnlySome(line, request.claimantPartyIds());
        apply(target, transition, context, request);
        followLines(claim, request.now());
        return target;
    }

    /**
     * Puts some of a line's claimants on a line of their own without moving it, for a conversion that finds they
     * were already being treated differently.
     */
    public ClaimLineEntity separate(UUID lineId, Set<UUID> claimantPartyIds) {
        ClaimLineEntity line = graph.line(lineId)
            .orElseThrow(() -> new IllegalArgumentException("No line " + lineId));
        return splitIfOnlySome(line, claimantPartyIds);
    }

    /** Moves a claim as a whole. Deciding the claim concludes each line that was still contested. */
    public void actOnClaim(UUID claimId, ClaimAction action, boolean mediationApplies, LocalDateTime now) {
        ClaimEntity claim = claim(claimId);
        ClaimContext context = claimContext(claim, now).toBuilder().mediationApplies(mediationApplies).build();
        ClaimTransition transition = ClaimStateMachine.find(context, action)
            .orElseThrow(() -> new ActionNotAllowedException(
                action + " is not allowed on a claim that is " + claim.getState()));
        final ClaimState next = transition.target().apply(context);
        if (action == ClaimAction.DECIDE) {
            graph.lines(claimId).stream()
                .filter(l -> l.getState() == LineState.IN_CASE_MANAGEMENT)
                .forEach(l -> {
                    l.setState(LineState.ENDED);
                    l.setOutcome(LineOutcome.JUDGMENT_AFTER_HEARING);
                    l.setUpdatedAt(now);
                });
        }
        if (action == ClaimAction.DISMISS_FEE_UNPAID || action == ClaimAction.CANCEL_UNISSUED) {
            LineOutcome outcome = action == ClaimAction.CANCEL_UNISSUED
                ? LineOutcome.NOT_PROCEEDED : LineOutcome.DISMISSED;
            graph.lines(claimId).stream()
                .filter(l -> l.getState() != LineState.ENDED)
                .forEach(l -> {
                    l.setState(LineState.ENDED);
                    l.setOutcome(outcome);
                    l.setUpdatedAt(now);
                });
        }
        if (action == ClaimAction.VACATE_HEARING || action == ClaimAction.HOLD_HEARING) {
            claim.setHearingFeeDueOn(null);
            claim.setHearingFeePaid(false);
        }
        claim.setState(next);
    }

    /** CPR 3.7: the notice of hearing says when the hearing fee is due. A fact about a listed claim, not a step. */
    public void hearingFeeDue(UUID claimId, LocalDate dueOn) {
        claim(claimId).setHearingFeeDueOn(dueOn);
    }

    /** The fee was paid, remitted, or none was due. */
    public void hearingFeeSettled(UUID claimId) {
        claim(claimId).setHearingFeePaid(true);
    }

    public void hold(UUID claimId, HoldMachine.HoldAction action) {
        ClaimEntity claim = claim(claimId);
        claim.setHold(HoldMachine.apply(claim.getHold(), action).orElseThrow(
            () -> new ActionNotAllowedException(action + " is not allowed while the claim is " + claim.getHold())));
    }

    public void holdLine(UUID lineId, HoldMachine.HoldAction action) {
        ClaimLineEntity line = graph.line(lineId).orElseThrow();
        line.setHold(HoldMachine.apply(line.getHold(), action).orElseThrow(
            () -> new ActionNotAllowedException(action + " is not allowed while the line is " + line.getHold())));
    }

    /** The actions open on a line now. */
    public List<LineTransition> available(UUID lineId, LocalDateTime now) {
        ClaimLineEntity line = graph.line(lineId).orElseThrow();
        return LineStateMachine.available(
            lineContext(claim(line.getClaimId()), line, LineRequest.of(null, now)));
    }

    /**
     * Lets the claim follow its lines: case management starts once pleadings are complete, a claim with no open line
     * closes, and a closed claim opens again if a judgment is set aside.
     */
    public void followLines(ClaimEntity claim, LocalDateTime now) {
        for (ClaimAction action : List.of(ClaimAction.CLOSE, ClaimAction.REOPEN, ClaimAction.START_CASE_MANAGEMENT)) {
            ClaimContext context = claimContext(claim, now);
            ClaimStateMachine.find(context, action)
                .ifPresent(transition -> claim.setState(transition.target().apply(context)));
        }
    }

    public LineContext lineContext(ClaimEntity claim, ClaimLineEntity line, LineRequest request) {
        Hold hold = claim.getHold() != null && claim.getHold() != Hold.NONE ? claim.getHold() : line.getHold();
        return LineContext.builder()
            .category(claim.getCategory())
            .claimState(claim.getState())
            .state(line.getState())
            .hold(hold)
            .responseType(line.getResponseType())
            .outcome(line.getOutcome())
            .liabilityDecided(line.isLiabilityDecided())
            .servedAt(line.getServedAt())
            .responseDeadline(line.getResponseDeadline())
            .stepDeadline(line.getStepDeadline())
            .now(request.now())
            .claimantsOnLine(graph.claimantPartyIds(line).size())
            .claimantsOnClaim(graph.claimParties(claim.getId(), Capacity.CLAIMANT).size())
            .otherClaimantsConsent(request.otherClaimantsConsent())
            .outcomeOnConclusion(request.outcomeOnConclusion())
            .build();
    }

    public ClaimContext claimContext(ClaimEntity claim, LocalDateTime now) {
        return ClaimContext.builder()
            .state(claim.getState())
            .hold(claim.getHold())
            .lines(graph.lines(claim.getId()).stream()
                       .map(l -> new ClaimContext.LineSnapshot(
                           l.getState(), l.getResponseDeadline() != null && now.isAfter(l.getResponseDeadline())))
                       .toList())
            .hearingFeeOverdue(!claim.isHearingFeePaid() && claim.getHearingFeeDueOn() != null
                                   && now.toLocalDate().isAfter(claim.getHearingFeeDueOn()))
            .build();
    }

    private void apply(ClaimLineEntity line, LineTransition transition, LineContext context, LineRequest request) {
        LocalDateTime now = request.now();
        LineState next = transition.target().apply(context);
        switch (request.action()) {
            case NOTIFY_CLAIM -> {
                LocalDateTime detailsDue = now.toLocalDate().plusDays(DETAILS_DAYS).atTime(16, 0);
                line.setStepDeadline(line.getStepDeadline() != null && line.getStepDeadline().isBefore(detailsDue)
                                         ? line.getStepDeadline() : detailsDue);
            }
            case SERVE -> served(line, now);
            case ACKNOWLEDGE_SERVICE -> {
                line.setAcknowledgedAt(now);
                line.setResponseDeadline(line.getServedAt().plusDays(RESPONSE_DAYS_ACKNOWLEDGED));
            }
            case EXTEND_TIME -> {
                if (request.extensionDays() < 1 || request.extensionDays() > MAX_EXTENSION_DAYS) {
                    throw new ActionNotAllowedException(
                        "An agreed extension is between 1 and " + MAX_EXTENSION_DAYS + " days");
                }
                line.setResponseDeadline(line.getResponseDeadline().plusDays(request.extensionDays()));
            }
            case RESPOND -> {
                if (request.responseType() == null) {
                    throw new ActionNotAllowedException("A response needs a type");
                }
                line.setResponseType(request.responseType());
                line.setAmountAdmitted(request.amountAdmitted());
                line.setRespondedAt(now);
                line.setStepDeadline(now.plusDays(CLAIMANT_DAYS));
            }
            case REQUEST_DEFAULT_JUDGMENT, REQUEST_JUDGMENT_ON_ADMISSION ->
                // For an unspecified amount judgment decides liability and the amount is still to be decided.
                line.setLiabilityDecided(next == LineState.IN_CASE_MANAGEMENT);
            case SET_ASIDE_JUDGMENT -> {
                line.setLiabilityDecided(false);
                line.setResponseDeadline(now.plusDays(RESPONSE_DAYS));
            }
            default -> {
                // The action only moves the line.
            }
        }
        if (next != LineState.AWAITING_RESPONSE && next != LineState.AWAITING_CLAIMANT
            && next != LineState.AWAITING_PARTICULARS) {
            line.setStepDeadline(null);
        }
        line.setState(next);
        line.setOutcome(transition.outcome().apply(context));
        line.setUpdatedAt(now);
    }

    private void served(ClaimLineEntity line, LocalDateTime now) {
        line.setState(LineState.AWAITING_RESPONSE);
        line.setServedAt(now);
        line.setStepDeadline(null);
        line.setResponseDeadline(now.plusDays(RESPONSE_DAYS));
    }

    /**
     * A line stands for claimants who are treated alike. When something is done for only some of them, they move to
     * a line of their own that starts as a copy of this one, and the rest stay here. That is open only where each
     * claimant has their own claim; claimants who hold the claim jointly move together.
     */
    private ClaimLineEntity splitIfOnlySome(ClaimLineEntity line, Set<UUID> claimantPartyIds) {
        Set<UUID> onLine = graph.claimantPartyIds(line);
        if (claimantPartyIds == null || claimantPartyIds.isEmpty() || claimantPartyIds.equals(onLine)) {
            return line;
        }
        if (!onLine.containsAll(claimantPartyIds)) {
            throw new ActionNotAllowedException("Not every named claimant is on this line");
        }
        if (claim(line.getClaimId()).isJointlyHeld()) {
            throw new ActionNotAllowedException(
                "The claimants hold this claim jointly, so this cannot be done for only some of them");
        }
        ClaimLineEntity split = ClaimLineEntity.builder()
            .id(UUID.randomUUID())
            .caseReference(line.getCaseReference())
            .claimId(line.getClaimId())
            .defendantClaimPartyId(line.getDefendantClaimPartyId())
            .state(line.getState())
            .hold(line.getHold())
            .responseType(line.getResponseType())
            .amountAdmitted(line.getAmountAdmitted())
            .servedAt(line.getServedAt())
            .acknowledgedAt(line.getAcknowledgedAt())
            .responseDeadline(line.getResponseDeadline())
            .respondedAt(line.getRespondedAt())
            .stepDeadline(line.getStepDeadline())
            .liabilityDecided(line.isLiabilityDecided())
            .outcome(line.getOutcome())
            .build();
        graph.lines().add(split);
        for (ClaimLineClaimantEntity pair : new ArrayList<>(graph.lineClaimants())) {
            if (pair.getClaimLineId().equals(line.getId())
                && claimantPartyIds.contains(partyOf(pair.getClaimantClaimPartyId()))) {
                pair.setClaimLineId(split.getId());
            }
        }
        return split;
    }

    private List<ClaimPartyEntity> link(ClaimEntity claim, List<UUID> partyIds, Capacity capacity) {
        List<ClaimPartyEntity> linked = new ArrayList<>();
        int rank = 1;
        for (UUID partyId : partyIds) {
            ClaimPartyEntity claimParty = ClaimPartyEntity.builder()
                .id(UUID.randomUUID())
                .caseReference(graph.caseReference())
                .claimId(claim.getId())
                .partyId(partyId)
                .capacity(capacity)
                .rank(rank++)
                .build();
            graph.claimParties().add(claimParty);
            linked.add(claimParty);
        }
        return linked;
    }

    private ClaimLineClaimantEntity pair(ClaimLineEntity line, UUID claimantClaimPartyId) {
        return ClaimLineClaimantEntity.builder()
            .id(UUID.randomUUID())
            .caseReference(graph.caseReference())
            .claimId(line.getClaimId())
            .claimLineId(line.getId())
            .defendantClaimPartyId(line.getDefendantClaimPartyId())
            .claimantClaimPartyId(claimantClaimPartyId)
            .build();
    }

    private UUID partyOf(UUID claimPartyId) {
        return graph.claimParties().stream()
            .filter(cp -> cp.getId().equals(claimPartyId))
            .map(ClaimPartyEntity::getPartyId)
            .findFirst()
            .orElseThrow();
    }

    private ClaimEntity claim(UUID claimId) {
        return graph.claim(claimId).orElseThrow(() -> new IllegalArgumentException("No claim " + claimId));
    }
}
