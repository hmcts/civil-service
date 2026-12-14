package uk.gov.hmcts.reform.civil.multiparty.model;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Everything the new model holds about one case: its parties, claims, positions, groups, agents, appointments and
 * judgments. Loaded in one go ({@code CaseParticipationStore}) and read by the state machines, the access policy and
 * the case view, so none of them queries the tables on its own.
 */
public final class CaseParticipation {

    private final CaseRecordEntity caseRecord;
    private final List<PartyEntity> parties;
    private final List<ClaimEntity> claims;
    private final List<ClaimPartyEntity> positions;
    private final List<PartyGroupEntity> groups;
    private final List<AgentEntity> agents;
    private final List<AppointmentEntity> appointments;
    private final List<JudgmentEntity> judgments;

    private CaseParticipation(Builder builder) {
        this.caseRecord = builder.caseRecord;
        this.parties = new ArrayList<>(builder.parties);
        this.claims = new ArrayList<>(builder.claims);
        this.positions = new ArrayList<>(builder.positions);
        this.groups = new ArrayList<>(builder.groups);
        this.agents = new ArrayList<>(builder.agents);
        this.appointments = new ArrayList<>(builder.appointments);
        this.judgments = new ArrayList<>(builder.judgments);
    }

    public static Builder builder(long caseReference) {
        return new Builder(caseReference);
    }

    public long caseReference() {
        return caseRecord.getCaseReference();
    }

    public CaseRecordEntity caseRecord() {
        return caseRecord;
    }

    /** Parties in display order. */
    public List<PartyEntity> parties() {
        return sorted(parties, Comparator.comparingInt(PartyEntity::getDisplayOrder));
    }

    /** Claims in claim-number order. */
    public List<ClaimEntity> claims() {
        return sorted(claims, Comparator.comparingInt(ClaimEntity::getClaimNumber));
    }

    public List<ClaimPartyEntity> positions() {
        return List.copyOf(positions);
    }

    public List<PartyGroupEntity> groups() {
        return List.copyOf(groups);
    }

    public List<AgentEntity> agents() {
        return List.copyOf(agents);
    }

    public List<AppointmentEntity> appointments() {
        return List.copyOf(appointments);
    }

    public List<JudgmentEntity> judgments() {
        return List.copyOf(judgments);
    }

    public CaseParticipation add(PartyEntity party) {
        parties.add(party);
        return this;
    }

    public CaseParticipation add(ClaimEntity claim) {
        claims.add(claim);
        return this;
    }

    public CaseParticipation add(ClaimPartyEntity position) {
        positions.add(position);
        return this;
    }

    public CaseParticipation add(PartyGroupEntity group) {
        groups.add(group);
        return this;
    }

    public CaseParticipation add(AgentEntity agent) {
        agents.add(agent);
        return this;
    }

    public CaseParticipation add(AppointmentEntity appointment) {
        appointments.add(appointment);
        return this;
    }

    public CaseParticipation add(JudgmentEntity judgment) {
        judgments.add(judgment);
        return this;
    }

    /** The next free claim number on the case. */
    public int nextClaimNumber() {
        return claims.stream().mapToInt(ClaimEntity::getClaimNumber).max().orElse(0) + 1;
    }

    public PartyEntity party(UUID partyId) {
        return find(parties, PartyEntity::getId, partyId, "party");
    }

    public ClaimEntity claim(UUID claimId) {
        return find(claims, ClaimEntity::getId, claimId, "claim");
    }

    public AgentEntity agent(UUID agentId) {
        return find(agents, AgentEntity::getId, agentId, "agent");
    }

    public Optional<PartyEntity> partyInSlot(LegacySlot slot) {
        return parties.stream().filter(party -> party.getLegacySlot() == slot).findFirst();
    }

    public Optional<ClaimPartyEntity> position(UUID claimId, UUID partyId) {
        return positions.stream()
            .filter(position -> position.getClaimId().equals(claimId) && position.getPartyId().equals(partyId))
            .findFirst();
    }

    /** The positions on a claim: claimants first, then each side in the parties' display order. */
    public List<ClaimPartyEntity> positionsOn(UUID claimId) {
        return positions.stream()
            .filter(position -> position.getClaimId().equals(claimId))
            .sorted(Comparator.comparing(ClaimPartyEntity::getCapacity)
                .thenComparingInt(position -> displayOrder(position.getPartyId())))
            .toList();
    }

    public List<ClaimPartyEntity> positionsOn(UUID claimId, Capacity capacity) {
        return positionsOn(claimId).stream().filter(position -> position.getCapacity() == capacity).toList();
    }

    /** A party's positions, in claim-number order. */
    public List<ClaimPartyEntity> positionsOf(UUID partyId) {
        return positions.stream()
            .filter(position -> position.getPartyId().equals(partyId))
            .sorted(Comparator.comparingInt(position -> claimNumber(position.getClaimId())))
            .toList();
    }

    private int displayOrder(UUID partyId) {
        return parties.stream().filter(party -> party.getId().equals(partyId)).findFirst()
            .map(PartyEntity::getDisplayOrder).orElse(Integer.MAX_VALUE);
    }

    private int claimNumber(UUID claimId) {
        return claims.stream().filter(claim -> claim.getId().equals(claimId)).findFirst()
            .map(ClaimEntity::getClaimNumber).orElse(Integer.MAX_VALUE);
    }

    /** The original claims, without counterclaims and additional claims. */
    public List<ClaimEntity> mainClaims() {
        return claims().stream().filter(claim -> !claim.isPart20()).toList();
    }

    public List<ClaimEntity> claimsArisingFrom(UUID claimId) {
        return claims().stream().filter(claim -> claimId.equals(claim.getArisesFromClaimId())).toList();
    }

    /** The parties a group stands for, in display order. */
    public List<PartyEntity> members(UUID groupId) {
        PartyGroupEntity group = find(groups, PartyGroupEntity::getId, groupId, "party group");
        return parties().stream().filter(party -> group.getMemberIds().contains(party.getId())).toList();
    }

    /** The parties an appointment covers: its party, or every current member of its group. */
    public Set<UUID> partiesCoveredBy(AppointmentEntity appointment) {
        if (appointment.getPartyId() != null) {
            return Set.of(appointment.getPartyId());
        }
        return members(appointment.getPartyGroupId()).stream()
            .map(PartyEntity::getId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public List<AppointmentEntity> activeAppointments(LocalDateTime at) {
        return appointments.stream().filter(appointment -> appointment.isActiveAt(at)).toList();
    }

    /** The representatives currently acting for a party on a claim. */
    public List<AgentEntity> representativesOf(UUID partyId, UUID claimId, LocalDateTime at) {
        return activeAppointments(at).stream()
            .filter(appointment -> appointment.getClaimIds().contains(claimId))
            .filter(appointment -> partiesCoveredBy(appointment).contains(partyId))
            .map(appointment -> agent(appointment.getAgentId()))
            .filter(AgentEntity::isRepresentative)
            .distinct()
            .toList();
    }

    private static <T> List<T> sorted(List<T> items, Comparator<T> order) {
        List<T> copy = new ArrayList<>(items);
        copy.sort(order);
        return List.copyOf(copy);
    }

    private static <T> T find(List<T> items, Function<T, UUID> id, UUID wanted, String what) {
        return items.stream()
            .filter(item -> id.apply(item).equals(wanted))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("No " + what + " " + wanted + " on this case"));
    }

    /** Collects the rows for one case. */
    public static final class Builder {

        private CaseRecordEntity caseRecord;
        private final List<PartyEntity> parties = new ArrayList<>();
        private final List<ClaimEntity> claims = new ArrayList<>();
        private final List<ClaimPartyEntity> positions = new ArrayList<>();
        private final List<PartyGroupEntity> groups = new ArrayList<>();
        private final List<AgentEntity> agents = new ArrayList<>();
        private final List<AppointmentEntity> appointments = new ArrayList<>();
        private final List<JudgmentEntity> judgments = new ArrayList<>();

        private Builder(long caseReference) {
            this.caseRecord = new CaseRecordEntity().setCaseReference(caseReference);
        }

        public Builder caseRecord(CaseRecordEntity record) {
            this.caseRecord = record;
            return this;
        }

        public Builder parties(List<PartyEntity> rows) {
            parties.addAll(rows);
            return this;
        }

        public Builder claims(List<ClaimEntity> rows) {
            claims.addAll(rows);
            return this;
        }

        public Builder positions(List<ClaimPartyEntity> rows) {
            positions.addAll(rows);
            return this;
        }

        public Builder groups(List<PartyGroupEntity> rows) {
            groups.addAll(rows);
            return this;
        }

        public Builder agents(List<AgentEntity> rows) {
            agents.addAll(rows);
            return this;
        }

        public Builder appointments(List<AppointmentEntity> rows) {
            appointments.addAll(rows);
            return this;
        }

        public Builder judgments(List<JudgmentEntity> rows) {
            judgments.addAll(rows);
            return this;
        }

        public CaseParticipation build() {
            return new CaseParticipation(this);
        }
    }

    /** Index of parties by id, for callers that look many up. */
    public Map<UUID, PartyEntity> partiesById() {
        return parties.stream().collect(Collectors.toMap(PartyEntity::getId, Function.identity()));
    }
}
