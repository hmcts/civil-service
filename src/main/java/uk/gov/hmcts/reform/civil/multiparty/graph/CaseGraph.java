package uk.gov.hmcts.reform.civil.multiparty.graph;

import java.time.LocalDate;
import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineClaimantEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Everything the multiparty tables hold for one case, loaded once. Access rules, the CCD projection and the screens
 * all read the case through this, so none of them queries the tables for itself.
 */
public record CaseGraph(
    long caseReference,
    List<PartyEntity> parties,
    List<ClaimEntity> claims,
    List<ClaimPartyEntity> claimParties,
    List<ClaimLineEntity> lines,
    List<ClaimLineClaimantEntity> lineClaimants,
    List<EngagementEntity> engagements
) {

    public boolean isEmpty() {
        return parties.isEmpty() && claims.isEmpty();
    }

    public Optional<PartyEntity> party(UUID partyId) {
        return parties.stream().filter(p -> p.getId().equals(partyId)).findFirst();
    }

    public Optional<ClaimEntity> claim(UUID claimId) {
        return claims.stream().filter(c -> c.getId().equals(claimId)).findFirst();
    }

    public Optional<ClaimLineEntity> line(UUID lineId) {
        return lines.stream().filter(l -> l.getId().equals(lineId)).findFirst();
    }

    public List<ClaimEntity> claimsInOrder() {
        return claims.stream().sorted(Comparator.comparingInt(ClaimEntity::getSequence)).toList();
    }

    public List<ClaimPartyEntity> claimParties(UUID claimId, Capacity capacity) {
        return claimParties.stream()
            .filter(cp -> cp.getClaimId().equals(claimId) && cp.getCapacity() == capacity)
            .sorted(Comparator.comparingInt(ClaimPartyEntity::getRank))
            .toList();
    }

    public List<ClaimLineEntity> lines(UUID claimId) {
        Map<UUID, Integer> defendantRank = claimParties.stream()
            .collect(Collectors.toMap(ClaimPartyEntity::getId, ClaimPartyEntity::getRank));
        return lines.stream()
            .filter(l -> l.getClaimId().equals(claimId))
            .sorted(Comparator.comparingInt((ClaimLineEntity l) -> defendantRank.getOrDefault(
                l.getDefendantClaimPartyId(), 0)).thenComparing(ClaimLineEntity::getId))
            .toList();
    }

    /** The party who is the defendant on a line. */
    public UUID defendantPartyId(ClaimLineEntity line) {
        return partyIdOf(line.getDefendantClaimPartyId());
    }

    /** The parties who are the claimants on a line. */
    public Set<UUID> claimantPartyIds(ClaimLineEntity line) {
        return lineClaimants.stream()
            .filter(lc -> lc.getClaimLineId().equals(line.getId()))
            .map(lc -> partyIdOf(lc.getClaimantClaimPartyId()))
            .collect(Collectors.toSet());
    }

    /** Every party on either side of a line. */
    public Set<UUID> partyIdsOn(ClaimLineEntity line) {
        Set<UUID> ids = new HashSet<>(claimantPartyIds(line));
        ids.add(defendantPartyId(line));
        return ids;
    }

    /** The names of those representing a party on a claim on this day. */
    public List<String> representativesOf(UUID partyId, UUID claimId, LocalDate day) {
        return engagements.stream()
            .filter(e -> e.getKind() == EngagementKind.REPRESENTATIVE)
            .filter(e -> e.currentOn(day) && e.covers(partyId, claimId))
            .map(e -> e.getName() == null ? e.getOrganisationId() : e.getName())
            .distinct().sorted().toList();
    }

    public Map<UUID, PartyEntity> partiesById() {
        return parties.stream().collect(Collectors.toMap(PartyEntity::getId, Function.identity()));
    }

    private UUID partyIdOf(UUID claimPartyId) {
        return claimParties.stream()
            .filter(cp -> cp.getId().equals(claimPartyId))
            .map(ClaimPartyEntity::getPartyId)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("No claim party " + claimPartyId));
    }
}
