package uk.gov.hmcts.reform.civil.multiparty.model;

import uk.gov.hmcts.reform.civil.multiparty.state.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds a case's rows on the new model. Ids are derived from the case reference and a counter, so the same calls
 * always produce the same ids; seeded cases and tests can refer to rows across runs.
 */
public final class ParticipationBuilder {

    /** Response period once particulars are served: CPR 10.3(1)(b) and 15.4(1)(a). */
    public static final int RESPONSE_DAYS = 14;

    private final long caseReference;
    private final LocalDateTime now;
    private final CaseParticipation participation;
    private int sequence;
    private int partyOrder;

    private ParticipationBuilder(long caseReference, LocalDateTime now) {
        this.caseReference = caseReference;
        this.now = now;
        this.participation = CaseParticipation.builder(caseReference).build();
    }

    public static ParticipationBuilder forCase(long caseReference, LocalDateTime now) {
        return new ParticipationBuilder(caseReference, now);
    }

    /** Continues building on an existing case, for example to add a counterclaim. */
    public static ParticipationBuilder onto(CaseParticipation existing, LocalDateTime now) {
        ParticipationBuilder builder = new ParticipationBuilder(existing, now);
        builder.partyOrder = existing.parties().size();
        builder.sequence = existing.parties().size() + existing.claims().size() + existing.positions().size()
            + existing.groups().size() + existing.agents().size() + existing.appointments().size()
            + existing.judgments().size();
        return builder;
    }

    private ParticipationBuilder(CaseParticipation existing, LocalDateTime now) {
        this.caseReference = existing.caseReference();
        this.now = now;
        this.participation = existing;
    }

    public PartyEntity individual(String firstName, String lastName) {
        return addParty(new PartyEntity()
            .setPartyType(PartyType.INDIVIDUAL)
            .setFirstName(firstName)
            .setLastName(lastName));
    }

    public PartyEntity company(String name) {
        return addParty(new PartyEntity()
            .setPartyType(PartyType.COMPANY)
            .setOrganisationName(name));
    }

    public PartyEntity addParty(PartyEntity party) {
        party.setId(nextId("party"))
            .setCaseReference(caseReference)
            .setDisplayOrder(++partyOrder);
        participation.add(party);
        return party;
    }

    public ClaimEntity claim(ClaimCategory category, String amount, String description) {
        return addClaim(ClaimKind.CLAIM, null, category, amount, description);
    }

    public ClaimEntity counterclaim(ClaimEntity arisesFrom, ClaimCategory category, String amount, String description) {
        return addClaim(ClaimKind.COUNTERCLAIM, arisesFrom, category, amount, description);
    }

    public ClaimEntity additionalClaim(ClaimEntity arisesFrom, ClaimCategory category, String amount,
                                       String description) {
        return addClaim(ClaimKind.ADDITIONAL_CLAIM, arisesFrom, category, amount, description);
    }

    private ClaimEntity addClaim(ClaimKind kind, ClaimEntity arisesFrom, ClaimCategory category, String amount,
                                 String description) {
        ClaimEntity claim = new ClaimEntity()
            .setId(nextId("claim"))
            .setCaseReference(caseReference)
            .setClaimNumber(participation.nextClaimNumber())
            .setKind(kind)
            .setArisesFromClaimId(arisesFrom == null ? null : arisesFrom.getId())
            .setCategory(category)
            .setAmountClaimed(amount == null ? null : new BigDecimal(amount))
            .setDescription(description)
            .setState(ClaimState.ISSUED)
            .setIssuedOn(now.toLocalDate());
        participation.add(claim);
        return claim;
    }

    public ClaimPartyEntity claimant(ClaimEntity claim, PartyEntity party) {
        return addPosition(claim, party, Capacity.CLAIMANT, PositionState.ACTIVE);
    }

    /** A defendant who has been served with the claim form and particulars, so their response period is running. */
    public ClaimPartyEntity defendant(ClaimEntity claim, PartyEntity party) {
        return addPosition(claim, party, Capacity.DEFENDANT, PositionState.AWAITING_RESPONSE)
            .setClaimFormServed(now)
            .setDeadline(now.plusDays(RESPONSE_DAYS));
    }

    public ClaimPartyEntity addPosition(ClaimEntity claim, PartyEntity party, Capacity capacity, PositionState state) {
        ClaimPartyEntity position = new ClaimPartyEntity()
            .setId(nextId("position"))
            .setCaseReference(caseReference)
            .setClaimId(claim.getId())
            .setPartyId(party.getId())
            .setCapacity(capacity)
            .setState(state);
        participation.add(position);
        return position;
    }

    public PartyGroupEntity group(String name, Collection<PartyEntity> members) {
        PartyGroupEntity group = new PartyGroupEntity()
            .setId(nextId("group"))
            .setCaseReference(caseReference)
            .setName(name);
        group.getMemberIds().addAll(members.stream().map(PartyEntity::getId).collect(Collectors.toSet()));
        participation.add(group);
        return group;
    }

    public AgentEntity representative(String firmName, String organisationId) {
        return addAgent(AgentKind.REPRESENTATIVE, firmName, organisationId);
    }

    public AgentEntity witness(String name) {
        return addAgent(AgentKind.WITNESS, name, null);
    }

    public AgentEntity expert(String name) {
        return addAgent(AgentKind.EXPERT, name, null);
    }

    private AgentEntity addAgent(AgentKind kind, String name, String organisationId) {
        AgentEntity agent = new AgentEntity()
            .setId(nextId("agent"))
            .setCaseReference(caseReference)
            .setKind(kind)
            .setName(name)
            .setOrganisationId(organisationId);
        participation.add(agent);
        return agent;
    }

    public AppointmentEntity appoint(AgentEntity agent, PartyEntity party, ClaimEntity... claims) {
        return addAppointment(agent, claims).setPartyId(party.getId());
    }

    public AppointmentEntity appoint(AgentEntity agent, PartyGroupEntity group, ClaimEntity... claims) {
        return addAppointment(agent, claims).setPartyGroupId(group.getId());
    }

    private AppointmentEntity addAppointment(AgentEntity agent, ClaimEntity... claims) {
        AppointmentEntity appointment = new AppointmentEntity()
            .setId(nextId("appointment"))
            .setCaseReference(caseReference)
            .setAgentId(agent.getId())
            .setStarts(now);
        appointment.getClaimIds().addAll(Arrays.stream(claims).map(ClaimEntity::getId).toList());
        participation.add(appointment);
        return appointment;
    }

    public JudgmentEntity judgment(ClaimEntity claim, PartyEntity against, JudgmentKind kind, BigDecimal amount,
                                   Collection<UUID> inFavourOf) {
        JudgmentEntity judgment = new JudgmentEntity()
            .setId(nextId("judgment"))
            .setCaseReference(caseReference)
            .setClaimId(claim.getId())
            .setAgainstPartyId(against.getId())
            .setKind(kind)
            .setAmount(amount)
            .setEntered(now);
        judgment.getInFavourOfPartyIds().addAll(inFavourOf);
        participation.add(judgment);
        return judgment;
    }

    public CaseParticipation build() {
        return participation;
    }

    private UUID nextId(String kind) {
        String seed = caseReference + ":" + kind + ":" + (++sequence);
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
    }
}
