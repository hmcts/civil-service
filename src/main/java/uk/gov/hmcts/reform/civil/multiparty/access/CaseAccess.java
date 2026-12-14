package uk.gov.hmcts.reform.civil.multiparty.access;

import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The policy's answer for one user on one case. Views and event handlers ask it; none of them carries its own rules.
 *
 * @param partiesIAm  the parties the user is, as a litigant in person
 * @param actingFor   per claim, the parties the user may act for on it
 * @param internal    staff or judiciary, who see the whole case
 * @param staff       staff, who may also act for any party (for example to record a paper response)
 */
public record CaseAccess(
    CaseParticipation participation,
    Set<UUID> partiesIAm,
    Map<UUID, Set<UUID>> actingFor,
    boolean internal,
    boolean staff
) {

    /** Whether the user has any part in the case. CCD admits the user; this is the service's own view of it. */
    public boolean canOpenCase() {
        return internal || !partiesIAm.isEmpty() || actingFor.values().stream().anyMatch(set -> !set.isEmpty());
    }

    /** Every party the user acts for, on any claim. */
    public Set<UUID> partiesActedFor() {
        return actingFor.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
    }

    public Set<UUID> actingFor(UUID claimId) {
        return actingFor.getOrDefault(claimId, Set.of());
    }

    /** Whether the user is, or acts for, someone on this claim. */
    public boolean hasPartIn(UUID claimId) {
        return internal || !actingFor(claimId).isEmpty() || partiesIAm.stream()
            .anyMatch(party -> participation.position(claimId, party).isPresent());
    }

    /** How much of a claim the user sees: all of a claim they are on, the outline of the others on their case. */
    public Detail claimDetail(UUID claimId) {
        if (hasPartIn(claimId)) {
            return Detail.FULL;
        }
        return canOpenCase() ? Detail.OUTLINE : Detail.NONE;
    }

    /** How much the user sees of one party on one claim. */
    public Detail partyDetail(UUID claimId, UUID partyId) {
        if (internal || actingFor(claimId).contains(partyId) || partiesIAm.contains(partyId)) {
            return Detail.FULL;
        }
        return switch (claimDetail(claimId)) {
            case FULL -> Detail.SUMMARY;
            case OUTLINE -> Detail.OUTLINE;
            default -> Detail.NONE;
        };
    }

    /** Whether the user may take this action on this claim for every one of these parties. */
    public Decision mayAct(Action action, UUID claimId, Set<UUID> forParties) {
        if (forParties.isEmpty()) {
            return Decision.refused("The action names no party");
        }
        for (UUID partyId : forParties) {
            ClaimPartyEntity position = participation.position(claimId, partyId).orElse(null);
            if (position == null) {
                return Decision.refused(name(partyId) + " is not on claim " + claimNumber(claimId));
            }
            if (position.getCapacity() != action.actsAs()) {
                return Decision.refused(name(partyId) + " is not a " + action.actsAs().name().toLowerCase()
                    + " on claim " + claimNumber(claimId));
            }
            if (!staff && !actingFor(claimId).contains(partyId)) {
                return Decision.refused("You do not act for " + name(partyId) + " on claim " + claimNumber(claimId));
            }
        }
        if (action == Action.DECIDE && !staff) {
            // claimants on one claim decide together; one who disagrees leaves the claim instead
            List<UUID> others = participation.positionsOn(claimId).stream()
                .filter(position -> position.isClaimant() && position.getState() == PositionState.ACTIVE)
                .map(ClaimPartyEntity::getPartyId)
                .filter(party -> !forParties.contains(party))
                .toList();
            if (!others.isEmpty()) {
                return Decision.refused("The claimants on claim " + claimNumber(claimId)
                    + " decide together; this decision does not include " + name(others.getFirst()));
            }
        }
        return Decision.ALLOWED;
    }

    private String name(UUID partyId) {
        return participation.parties().stream()
            .filter(party -> party.getId().equals(partyId))
            .findFirst()
            .map(party -> party.displayName())
            .orElse("party " + partyId);
    }

    private String claimNumber(UUID claimId) {
        return participation.claims().stream()
            .filter(claim -> claim.getId().equals(claimId))
            .findFirst()
            .map(claim -> String.valueOf(claim.getClaimNumber()))
            .orElse(String.valueOf(claimId));
    }

    /** An allowed action, or the reason it is refused. */
    public record Decision(boolean allowed, String reason) {

        public static final Decision ALLOWED = new Decision(true, null);

        public static Decision refused(String reason) {
            return new Decision(false, reason);
        }

        public void orThrow() {
            if (!allowed) {
                throw new AccessRefused(reason);
            }
        }
    }
}
