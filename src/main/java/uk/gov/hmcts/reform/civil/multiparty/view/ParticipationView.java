package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.access.Detail;
import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The case as one user may see it: the claims they can see, and on each the parties at the detail the policy allows.
 * Two representatives opening the same case get different content from here. It is assembled on every read and
 * never stored.
 *
 * <p>The result goes into the case data as {@code mpClaims} (a CCD collection) and {@code mpPartiesSummary} (markdown
 * for a tab label, which needs no complex type in the definition).
 */
public final class ParticipationView {

    public static final String CLAIMS = "mpClaims";
    public static final String SUMMARY = "mpPartiesSummary";
    public static final String ACTING_FOR = "mpActingFor";

    private ParticipationView() {
    }

    public static Map<String, Object> forUser(CaseParticipation c, CaseAccess access, LocalDateTime now) {
        List<Map<String, Object>> claims = new ArrayList<>();
        for (ClaimEntity claim : c.claims()) {
            Detail claimDetail = access.claimDetail(claim.getId());
            if (claimDetail == Detail.NONE) {
                continue;
            }
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("number", claim.getClaimNumber());
            value.put("kind", claim.getKind().name());
            if (claim.getArisesFromClaimId() != null) {
                value.put("arisesFrom", c.claim(claim.getArisesFromClaimId()).getClaimNumber());
            }
            value.put("category", claim.getCategory().name());
            value.put("state", claim.getState().name());
            value.put("stayed", claim.isStayed() ? "Yes" : "No");
            value.put("detail", claimDetail.name());
            if (claimDetail == Detail.FULL) {
                value.put("description", claim.getDescription());
            }
            value.put("parties", c.positionsOn(claim.getId()).stream()
                .map(position -> partyOnClaim(c, access, position, now))
                .filter(map -> !map.isEmpty())
                .map(map -> item(map.get("partyId").toString(), map))
                .toList());
            claims.add(item(claim.getId().toString(), value));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(CLAIMS, claims);
        out.put(ACTING_FOR, access.partiesActedFor().stream()
            .map(id -> c.party(id).displayName())
            .sorted()
            .collect(Collectors.joining(", ")));
        out.put(SUMMARY, markdown(c, access, now));
        return out;
    }

    private static Map<String, Object> partyOnClaim(CaseParticipation c, CaseAccess access,
                                                    ClaimPartyEntity position, LocalDateTime now) {
        Detail detail = access.partyDetail(position.getClaimId(), position.getPartyId());
        Map<String, Object> value = new LinkedHashMap<>();
        if (detail == Detail.NONE) {
            return value;
        }
        PartyEntity party = c.party(position.getPartyId());
        value.put("partyId", party.getId().toString());
        value.put("name", party.displayName());
        value.put("capacity", position.getCapacity().name());
        if (detail.atLeast(Detail.SUMMARY)) {
            value.put("state", position.getState().name());
            if (position.getResponseType() != null) {
                value.put("response", position.getResponseType().name());
            }
            value.put("representedBy", c.representativesOf(party.getId(), position.getClaimId(), now).stream()
                .map(AgentEntity::getName)
                .collect(Collectors.joining(", ")));
        }
        if (detail == Detail.FULL) {
            putIfSet(value, "email", party.getEmail());
            putIfSet(value, "phone", party.getPhone());
            putIfSet(value, "address", party.getAddress());
            putIfSet(value, "deadline", position.getDeadline() == null ? null : position.getDeadline().toString());
            putIfSet(value, "amountAdmitted", position.getAmountAdmitted());
            putIfSet(value, "outcome", position.getOutcome() == null ? null : position.getOutcome().name());
        }
        value.put("detail", detail.name());
        return value;
    }

    private static String markdown(CaseParticipation c, CaseAccess access, LocalDateTime now) {
        StringBuilder out = new StringBuilder();
        for (ClaimEntity claim : c.claims()) {
            Detail claimDetail = access.claimDetail(claim.getId());
            if (claimDetail == Detail.NONE) {
                continue;
            }
            out.append("### Claim ").append(claim.getClaimNumber()).append(" (")
                .append(claim.getKind().name().toLowerCase().replace('_', ' ')).append(")\n\n")
                .append("| Party | Capacity | Step | Representative |\n|---|---|---|---|\n");
            for (ClaimPartyEntity position : c.positionsOn(claim.getId())) {
                Map<String, Object> party = partyOnClaim(c, access, position, now);
                if (party.isEmpty()) {
                    continue;
                }
                out.append("| ").append(party.get("name"))
                    .append(" | ").append(position.isClaimant() ? "Claimant" : "Defendant")
                    .append(" | ").append(party.containsKey("state") ? position.getState().label() : "")
                    .append(" | ").append(party.getOrDefault("representedBy", ""))
                    .append(" |\n");
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static Map<String, Object> item(String id, Map<String, Object> value) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", id);
        item.put("value", value);
        return item;
    }

    private static void putIfSet(Map<String, Object> out, String key, Object value) {
        if (value != null) {
            out.put(key, value);
        }
    }
}
