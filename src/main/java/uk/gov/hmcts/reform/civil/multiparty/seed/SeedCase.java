package uk.gov.hmcts.reform.civil.multiparty.seed;

import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.AgentKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyGroupEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyGroupMemberEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyKind;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Builds the parties, claims, groups and representatives of one case in memory, for the seed cases and for tests.
 */
public class SeedCase {

    private final CaseGraph graph;
    private final CaseLedger ledger;

    public SeedCase(long caseReference) {
        this.graph = new CaseGraph(
            caseReference, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
            new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
        this.ledger = new CaseLedger(graph);
    }

    public CaseGraph graph() {
        return graph;
    }

    public CaseLedger ledger() {
        return ledger;
    }

    public UUID company(String name, LegacySlot slot) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", "COMPANY");
        details.put("companyName", name);
        details.put("partyName", name);
        details.put("partyEmail", name.toLowerCase().replaceAll("[^a-z0-9]+", ".") + "@example.com");
        details.put("primaryAddress", Map.of("AddressLine1", "1 High Street", "PostTown", "Leeds",
                                             "PostCode", "LS1 1AA"));
        return party(PartyKind.COMPANY, name, null, slot, details);
    }

    public UUID individual(String firstName, String lastName, String idamId, LegacySlot slot) {
        String name = firstName + " " + lastName;
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", "INDIVIDUAL");
        details.put("individualFirstName", firstName);
        details.put("individualLastName", lastName);
        details.put("partyName", name);
        details.put("partyEmail", (firstName + "." + lastName).toLowerCase() + "@example.com");
        details.put("primaryAddress", Map.of("AddressLine1", "2 Low Road", "PostTown", "York",
                                             "PostCode", "YO1 7HH"));
        return party(PartyKind.INDIVIDUAL, name, idamId, slot, details);
    }

    public ClaimEntity claim(ClaimKind kind, ClaimCategory category, UUID originClaimId, String summary,
                             String amount, List<UUID> claimants, List<UUID> defendants, LocalDateTime issuedAt) {
        ClaimEntity claim = ledger.addClaim(kind, category, originClaimId, summary,
                                            amount == null ? null : new BigDecimal(amount), claimants, defendants);
        if (issuedAt != null) {
            ledger.issue(claim.getId(), issuedAt);
        }
        return claim;
    }

    public UUID group(String label, List<UUID> partyIds) {
        PartyGroupEntity group = PartyGroupEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference()).label(label).build();
        graph.groups().add(group);
        partyIds.forEach(partyId -> graph.groupMembers().add(
            PartyGroupMemberEntity.builder()
                .id(UUID.randomUUID()).caseReference(graph.caseReference())
                .groupId(group.getId()).partyId(partyId).build()));
        return group.getId();
    }

    public UUID agent(AgentKind kind, String name, String organisationId, String idamId) {
        AgentEntity agent = AgentEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .kind(kind).name(name).organisationId(organisationId).idamId(idamId).build();
        graph.agents().add(agent);
        return agent.getId();
    }

    /** Engages an agent for one party, on one claim or, when the claim is null, on every claim the party is on. */
    public void engageForParty(UUID agentId, UUID partyId, UUID claimId, LocalDate from, LocalDate until) {
        graph.engagements().add(AgentEngagementEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .agentId(agentId).partyId(partyId).claimId(claimId).startsOn(from).endsOn(until).build());
    }

    public void engageForGroup(UUID agentId, UUID groupId, UUID claimId, LocalDate from) {
        graph.engagements().add(AgentEngagementEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .agentId(agentId).partyGroupId(groupId).claimId(claimId).startsOn(from).build());
    }

    private UUID party(PartyKind kind, String name, String idamId, LegacySlot slot, Map<String, Object> details) {
        PartyEntity party = PartyEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .kind(kind).name(name).idamId(idamId).legacySlot(slot).details(details).build();
        graph.parties().add(party);
        return party.getId();
    }
}
