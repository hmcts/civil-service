package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.BreathingSpace;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.JudgmentKind;
import uk.gov.hmcts.reform.civil.multiparty.model.Online;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.ParticipationBuilder;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.model.Stay;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Applies actions to a case on the new model: fires the position machine, records the data the action carries, then
 * lets the claim move if its guards now hold. The cross-cutting machines act as a guard on everything here: nothing
 * moves on an offline case, nothing but a settlement or discontinuance moves on a stayed claim, and breathing space
 * blocks judgments against the debtor (inside {@link DefendantMachine}).
 *
 * <p>This class decides what may happen to the case; it does not decide who may do it. That is the access policy's job,
 * and callers check it first.
 */
public final class ClaimEngine {

    /** CPR 15.4(1)(b): 28 days after service of the particulars once an acknowledgment is filed. */
    static final int ACKNOWLEDGED_RESPONSE_DAYS = 28;
    /** CPR 15.5(1): the parties may agree up to 28 more days. */
    static final int MAX_AGREED_EXTENSION_DAYS = 28;
    /** Time for the claimant to decide on a response; Civil's applicant response deadline. */
    static final int CLAIMANT_DECISION_DAYS = 28;
    /** CPR 7.4(1)(b): particulars within 14 days of the claim form. */
    static final int PARTICULARS_DAYS = 14;

    public void serveClaimForm(CaseParticipation c, UUID claimId, UUID defendantId, boolean particularsServed,
                               LocalDateTime now) {
        ClaimPartyEntity position = position(c, claimId, defendantId);
        PositionState next = fireDefendant(c, position, DefendantMachine.Trigger.SERVE_CLAIM_FORM,
            PositionContext.of(c, position, now).withParticularsServed(particularsServed));
        position.setState(next).setClaimFormServed(now);
        position.setDeadline(next == PositionState.AWAITING_PARTICULARS
            ? now.plusDays(PARTICULARS_DAYS) : now.plusDays(ParticipationBuilder.RESPONSE_DAYS));
        advance(c, claimId, now);
    }

    public void serveParticulars(CaseParticipation c, UUID claimId, UUID defendantId, LocalDateTime now) {
        ClaimPartyEntity position = position(c, claimId, defendantId);
        position.setState(fireDefendant(c, position, DefendantMachine.Trigger.SERVE_PARTICULARS,
            PositionContext.of(c, position, now)));
        position.setDeadline(now.plusDays(ParticipationBuilder.RESPONSE_DAYS));
    }

    public void acknowledge(CaseParticipation c, UUID claimId, UUID defendantId, LocalDateTime now) {
        ClaimPartyEntity position = position(c, claimId, defendantId);
        fireDefendant(c, position, DefendantMachine.Trigger.ACKNOWLEDGE, PositionContext.of(c, position, now));
        // 14 days after the particulars becomes 28 (CPR 15.4(1)): the same deadline moved on by the difference
        position.setAcknowledged(now).setDeadline(position.getDeadline()
            .plusDays(ACKNOWLEDGED_RESPONSE_DAYS - ParticipationBuilder.RESPONSE_DAYS));
    }

    public void agreeExtension(CaseParticipation c, UUID claimId, UUID defendantId, int days, LocalDateTime now) {
        if (days < 1 || days > MAX_AGREED_EXTENSION_DAYS) {
            throw new TransitionRefused("An agreed extension is between 1 and 28 days (CPR 15.5(1))");
        }
        ClaimPartyEntity position = position(c, claimId, defendantId);
        fireDefendant(c, position, DefendantMachine.Trigger.AGREE_EXTENSION, PositionContext.of(c, position, now));
        position.setExtensionAgreed(now).setDeadline(position.getDeadline().plusDays(days));
    }

    public void respond(CaseParticipation c, UUID claimId, UUID defendantId, ResponseType response,
                        BigDecimal amountAdmitted, LocalDateTime now) {
        Objects.requireNonNull(response, "response");
        ClaimPartyEntity position = position(c, claimId, defendantId);
        position.setState(fireDefendant(c, position, DefendantMachine.Trigger.RESPOND,
            PositionContext.of(c, position, now).withResponse(response)));
        position.setResponseType(response)
            .setAmountAdmitted(amountAdmitted)
            .setResponded(now)
            .setDeadline(now.plusDays(CLAIMANT_DECISION_DAYS));
        advance(c, claimId, now);
    }

    public void requestDefaultJudgment(CaseParticipation c, UUID claimId, UUID defendantId, LocalDateTime now) {
        ClaimPartyEntity position = position(c, claimId, defendantId);
        PositionState next = fireDefendant(c, position, DefendantMachine.Trigger.REQUEST_DEFAULT_JUDGMENT,
            PositionContext.of(c, position, now));
        ClaimEntity claim = c.claim(claimId);
        position.setState(next).setDeadline(null);
        if (next == PositionState.ENDED) {
            position.setOutcome(Outcome.DEFAULT_JUDGMENT).setOutcomeDate(now);
        }
        // a specified claim gets judgment for the sum; an unspecified one for an amount the court decides (CPR 12.5)
        enterJudgment(c, claim, position, JudgmentKind.DEFAULT,
            claim.getCategory() == ClaimCategory.SPECIFIED ? claim.getAmountClaimed() : null, now);
        advance(c, claimId, now);
    }

    public void decide(CaseParticipation c, UUID claimId, UUID defendantId, ClaimantDecision decision,
                       LocalDateTime now) {
        Objects.requireNonNull(decision, "decision");
        ClaimPartyEntity position = position(c, claimId, defendantId);
        PositionState next = fireDefendant(c, position, DefendantMachine.Trigger.DECIDE,
            PositionContext.of(c, position, now).withDecision(decision));
        position.setState(next).setClaimantDecision(decision).setDeadline(null);
        if (next == PositionState.ENDED) {
            boolean accepted = decision == ClaimantDecision.ACCEPT_ADMISSION;
            position.setOutcome(accepted ? Outcome.JUDGMENT_BY_ADMISSION : Outcome.NOT_PURSUED).setOutcomeDate(now);
            if (accepted) {
                BigDecimal amount = position.getResponseType() == ResponseType.PART_ADMISSION
                    ? position.getAmountAdmitted() : c.claim(claimId).getAmountClaimed();
                enterJudgment(c, c.claim(claimId), position, JudgmentKind.ADMISSION, amount, now);
            }
        }
        advance(c, claimId, now);
    }

    /** Ends a party's position: settlement, discontinuance, dismissal, expiry of the claim form, or judgment. */
    public void end(CaseParticipation c, UUID claimId, UUID partyId, Outcome outcome, boolean othersConsent,
                    LocalDateTime now) {
        Objects.requireNonNull(outcome, "outcome");
        ClaimPartyEntity position = position(c, claimId, partyId);
        PositionContext context = PositionContext.of(c, position, now).withOutcome(outcome, othersConsent);
        checkCaseOnline(c);
        checkStay(c.claim(claimId), outcome);
        PositionState next = position.isDefendant()
            ? DefendantMachine.MACHINE.fire(position.getState(), DefendantMachine.Trigger.END, context)
            : ClaimantMachine.MACHINE.fire(position.getState(), ClaimantMachine.Trigger.END, context);
        position.setState(next).setOutcome(outcome).setOutcomeDate(now).setDeadline(null);
        advance(c, claimId, now);
    }

    /**
     * Brings a Part 20 claim: a counterclaim (CPR 20.4) or an additional claim (CPR 20.6, 20.7). The party bringing
     * it is the claimant on the new claim; the parties it is against are served with it and must respond.
     *
     * @param permissionGiven the court has given permission, where it is needed
     */
    public ClaimEntity bringPart20Claim(CaseParticipation c, UUID arisesFromClaimId, UUID byPartyId,
                                        Collection<PartyEntity> against, boolean counterclaim, ClaimCategory category,
                                        String amount, String description, boolean permissionGiven,
                                        LocalDateTime now) {
        checkCaseOnline(c);
        ClaimPartyEntity bringer = position(c, arisesFromClaimId, byPartyId);
        if (!bringer.isDefendant()) {
            throw new TransitionRefused("Only a defendant on the claim can bring a Part 20 claim in it (CPR 20.2)");
        }
        boolean withDefence = bringer.getState() == PositionState.AWAITING_RESPONSE;
        if (!withDefence && !permissionGiven) {
            throw new TransitionRefused("A Part 20 claim made after the defence needs the court's permission"
                + " (CPR 20.4(2)(b), 20.6(2), 20.7(3)(b))");
        }
        ParticipationBuilder builder = ParticipationBuilder.onto(c, now);
        ClaimEntity parent = c.claim(arisesFromClaimId);
        ClaimEntity claim = counterclaim
            ? builder.counterclaim(parent, category, amount, description)
            : builder.additionalClaim(parent, category, amount, description);
        builder.claimant(claim, c.party(byPartyId));
        against.forEach(party -> builder.defendant(claim, party));
        // the firms acting on the parent claim carry on acting for the same parties on the new one
        c.appointments().stream()
            .filter(appointment -> appointment.getClaimIds().contains(arisesFromClaimId))
            .filter(appointment -> {
                Set<UUID> covered = c.partiesCoveredBy(appointment);
                return covered.contains(byPartyId) || against.stream().anyMatch(p -> covered.contains(p.getId()));
            })
            .forEach(appointment -> appointment.getClaimIds().add(claim.getId()));
        return claim;
    }

    public void stay(CaseParticipation c, UUID claimId) {
        checkCaseOnline(c);
        ClaimEntity claim = c.claim(claimId);
        claim.setStay(CrossCuttingMachines.STAY.fire(claim.getStay(), CrossCuttingMachines.StayTrigger.STAY, null));
    }

    public void liftStay(CaseParticipation c, UUID claimId, LocalDateTime now) {
        checkCaseOnline(c);
        ClaimEntity claim = c.claim(claimId);
        claim.setStay(CrossCuttingMachines.STAY.fire(claim.getStay(), CrossCuttingMachines.StayTrigger.LIFT_STAY,
            null));
        advance(c, claimId, now);
    }

    public void enterBreathingSpace(CaseParticipation c, UUID partyId) {
        PartyEntity party = c.party(partyId);
        party.setBreathingSpace(CrossCuttingMachines.BREATHING_SPACE.fire(party.getBreathingSpace(),
            CrossCuttingMachines.BreathingSpaceTrigger.ENTER_BREATHING_SPACE, null));
    }

    public void liftBreathingSpace(CaseParticipation c, UUID partyId) {
        PartyEntity party = c.party(partyId);
        party.setBreathingSpace(CrossCuttingMachines.BREATHING_SPACE.fire(party.getBreathingSpace(),
            CrossCuttingMachines.BreathingSpaceTrigger.LIFT_BREATHING_SPACE, null));
    }

    public void takeOffline(CaseParticipation c, String reason) {
        c.caseRecord().setOnline(CrossCuttingMachines.ONLINE.fire(c.caseRecord().getOnline(),
            CrossCuttingMachines.OnlineTrigger.TAKE_OFFLINE, null)).setOfflineReason(reason);
    }

    /** The actions a defendant's position allows now, for screens driven by the party's state. */
    public Set<DefendantMachine.Trigger> availableTo(CaseParticipation c, ClaimPartyEntity position,
                                                     LocalDateTime now) {
        if (c.caseRecord().getOnline() == Online.OFFLINE || c.claim(position.getClaimId()).isStayed()) {
            return Set.of();
        }
        return DefendantMachine.MACHINE.available(position.getState(), PositionContext.of(c, position, now));
    }

    /**
     * Lets the claim move when its guards hold, after any change to one of its positions: refer to mediation or start
     * case management once the statements of case are closed, or end it once no defendant is left. Ending a claim
     * ends its claimants' positions too.
     */
    void advance(CaseParticipation c, UUID claimId, LocalDateTime now) {
        ClaimEntity claim = c.claim(claimId);
        if (claim.isStayed()) {
            return;
        }
        ClaimMachine.Context context = new ClaimMachine.Context(c, claim, now, false);
        for (ClaimMachine.Trigger trigger : List.of(ClaimMachine.Trigger.END, ClaimMachine.Trigger.REFER_TO_MEDIATION,
            ClaimMachine.Trigger.START_CASE_MANAGEMENT)) {
            var transition = ClaimMachine.MACHINE.find(claim.getState(), trigger, context);
            if (transition.isPresent()) {
                claim.setState(transition.get().to());
                if (claim.getState() == ClaimState.ENDED) {
                    claim.setOutcome(claimOutcome(c, claimId));
                    endClaimants(c, claim, now);
                }
                return;
            }
        }
    }

    /** Ends a claim by court order (for example strike-out), and every position on it. */
    public void endClaim(CaseParticipation c, UUID claimId, Outcome outcome, LocalDateTime now) {
        checkCaseOnline(c);
        ClaimEntity claim = c.claim(claimId);
        claim.setState(ClaimMachine.MACHINE.fire(claim.getState(), ClaimMachine.Trigger.END,
            new ClaimMachine.Context(c, claim, now, true))).setOutcome(outcome);
        c.positionsOn(claimId).stream()
            .filter(position -> !position.getState().isEnded())
            .forEach(position -> position.setState(PositionState.ENDED).setOutcome(outcome).setOutcomeDate(now)
                .setDeadline(null));
    }

    private void endClaimants(CaseParticipation c, ClaimEntity claim, LocalDateTime now) {
        c.positionsOn(claim.getId()).stream()
            .filter(position -> position.isClaimant() && !position.getState().isEnded())
            .forEach(position -> position.setState(PositionState.ENDED).setOutcome(claim.getOutcome())
                .setOutcomeDate(now));
    }

    /** One outcome for the claim when every defendant shares it; otherwise the claim simply ended with judgments. */
    private static Outcome claimOutcome(CaseParticipation c, UUID claimId) {
        Set<Outcome> outcomes = c.positionsOn(claimId).stream()
            .filter(ClaimPartyEntity::isDefendant)
            .map(ClaimPartyEntity::getOutcome)
            .collect(Collectors.toSet());
        return outcomes.size() == 1 ? outcomes.iterator().next() : Outcome.JUDGMENT;
    }

    private PositionState fireDefendant(CaseParticipation c, ClaimPartyEntity position,
                                        DefendantMachine.Trigger trigger, PositionContext context) {
        if (!position.isDefendant()) {
            throw new TransitionRefused(trigger + " applies to a defendant's position");
        }
        checkCaseOnline(c);
        checkStay(c.claim(position.getClaimId()), null);
        return DefendantMachine.MACHINE.fire(position.getState(), trigger, context);
    }

    private static void checkCaseOnline(CaseParticipation c) {
        if (c.caseRecord().getOnline() == Online.OFFLINE) {
            throw new TransitionRefused("The case has been taken offline: " + c.caseRecord().getOfflineReason());
        }
    }

    /** On a stayed claim only a settlement or discontinuance can happen (CPR 26.5(5)); lift the stay first. */
    private static void checkStay(ClaimEntity claim, Outcome ending) {
        if (claim.getStay() == Stay.STAYED && ending != Outcome.SETTLED && ending != Outcome.DISCONTINUED) {
            throw new TransitionRefused("Claim " + claim.getClaimNumber() + " is stayed");
        }
    }

    private static void enterJudgment(CaseParticipation c, ClaimEntity claim, ClaimPartyEntity against,
                                      JudgmentKind kind, BigDecimal amount, LocalDateTime now) {
        Set<UUID> inFavour = c.positionsOn(claim.getId()).stream()
            .filter(position -> position.isClaimant() && position.getState() == PositionState.ACTIVE)
            .map(ClaimPartyEntity::getPartyId)
            .collect(Collectors.toSet());
        ParticipationBuilder.onto(c, now).judgment(claim, c.party(against.getPartyId()), kind, amount, inFavour);
    }

    private static ClaimPartyEntity position(CaseParticipation c, UUID claimId, UUID partyId) {
        return c.position(claimId, partyId).orElseThrow(() -> new TransitionRefused(
            "Party " + partyId + " is not on claim " + claimId));
    }

    /** Whether a party is in breathing space; exposed for screens that explain why judgment is not available. */
    public static boolean inBreathingSpace(PartyEntity party) {
        return party.getBreathingSpace() == BreathingSpace.IN_BREATHING_SPACE;
    }
}
