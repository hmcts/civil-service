package uk.gov.hmcts.reform.civil.multiparty.seed;

import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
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
 * Builds the parties, claims and representatives of one case in memory, for the seed cases and for tests.
 */
public class SeedCase {

    private final CaseGraph graph;
    private final CaseLedger ledger;

    public SeedCase(long caseReference) {
        this.graph = new CaseGraph(
            caseReference, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
            new ArrayList<>(), new ArrayList<>());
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

    /**
     * Engages a firm for each of these parties, on one claim or, when the claim is null, on every claim each party
     * is on. The firm is its organisation id; the name is only what the screens show.
     */
    public void engageFirm(String name, String organisationId, List<UUID> partyIds, UUID claimId, LocalDate from) {
        partyIds.forEach(partyId -> engage(EngagementKind.REPRESENTATIVE, name, organisationId, null, partyId,
                                           claimId, from, null));
    }

    /** Engages one person or firm for one party. */
    public EngagementEntity engage(EngagementKind kind, String name, String organisationId, String idamId,
                                   UUID partyId, UUID claimId, LocalDate from, LocalDate until) {
        EngagementEntity engagement = EngagementEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .kind(kind).name(name).organisationId(organisationId).idamId(idamId)
            .partyId(partyId).claimId(claimId).startsOn(from).endsOn(until).build();
        graph.engagements().add(engagement);
        return engagement;
    }

    private UUID party(PartyKind kind, String name, String idamId, LegacySlot slot, Map<String, Object> details) {
        PartyEntity party = PartyEntity.builder()
            .id(UUID.randomUUID()).caseReference(graph.caseReference())
            .kind(kind).name(name).idamId(idamId).legacySlot(slot).details(details).build();
        graph.parties().add(party);
        return party.getId();
    }
}
