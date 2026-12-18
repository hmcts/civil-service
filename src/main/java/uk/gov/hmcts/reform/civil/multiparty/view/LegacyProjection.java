package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Rebuilds the numbered party fields of a case from its parties and claims, so everything that reads applicant1,
 * respondent2 and the rest (the Caseman mapper, robotics, work allocation, existing screens) carries on unchanged.
 *
 * <p>Only a case that fits the numbered model can be projected: one original claim with at most two claimants and two
 * defendants. A bigger case has no numbered form, which is the point of the new model.
 */
public final class LegacyProjection {

    private LegacyProjection() {
    }

    public static boolean fits(CaseGraph graph) {
        Optional<ClaimEntity> original = original(graph);
        return graph.claims().size() == 1 && original.isPresent()
            && graph.claimParties(original.get().getId(), Capacity.CLAIMANT).size() <= 2
            && graph.claimParties(original.get().getId(), Capacity.DEFENDANT).size() <= 2
            && graph.parties().stream().allMatch(p -> p.getLegacySlot() != null);
    }

    /** The numbered fields, or nothing for a case that does not fit them. */
    public static Map<String, Object> project(CaseGraph graph) {
        Map<String, Object> fields = new LinkedHashMap<>();
        if (!fits(graph)) {
            return fields;
        }
        for (PartyEntity party : graph.parties()) {
            fields.put(field(party.getLegacySlot()), party.getDetails());
        }
        fields.put("addApplicant2", yesNo(slot(graph, LegacySlot.APPLICANT2).isPresent()));
        fields.put("addRespondent2", yesNo(slot(graph, LegacySlot.RESPONDENT2).isPresent()));

        ClaimEntity claim = original(graph).orElseThrow();
        boolean specified = claim.getCategory() == ClaimCategory.SPEC;
        for (ClaimLineEntity line : graph.lines(claim.getId())) {
            PartyEntity defendant = graph.party(graph.defendantPartyId(line)).orElseThrow();
            String prefix = field(defendant.getLegacySlot());
            boolean split = split(graph, line);
            if (split && specified) {
                fields.put("defendantSingleResponseToBothClaimants", "No");
            }
            if (line.getResponseType() != null) {
                fields.put(responseTypeField(graph, line, specified), line.getResponseType().name());
            }
            if (!primary(graph, line)) {
                // The second claimant's line of a split 2v1 has only its own answer in the numbered form.
                continue;
            }
            if (line.getResponseDeadline() != null) {
                fields.put(prefix + "ResponseDeadline", line.getResponseDeadline().toString());
            }
            if (line.getRespondedAt() != null) {
                fields.put(prefix + "ResponseDate", line.getRespondedAt().toString());
            }
            if (line.getAcknowledgedAt() != null) {
                fields.put(prefix + "AcknowledgeNotificationDate", line.getAcknowledgedAt().toString());
            }
            if (line.getResponseType() != null) {
                fields.put(prefix + (specified ? "ClaimResponseTypeForSpec" : "ClaimResponseType"),
                           line.getResponseType().name());
            }
        }
        return fields;
    }

    /**
     * The numbered field that holds the defendant's answer to the claimants on this line. When a 2v1 defendant
     * answered the claimants differently, each has a line of their own and the numbered model keeps each answer in a
     * field of its own; otherwise the answer is in the defendant's own field.
     */
    public static String responseTypeField(CaseGraph graph, ClaimLineEntity line, boolean specified) {
        String prefix = field(graph.party(graph.defendantPartyId(line)).orElseThrow().getLegacySlot());
        Set<UUID> claimants = graph.claimantPartyIds(line);
        if (split(graph, line) && claimants.size() == 1) {
            LegacySlot claimant = graph.party(claimants.iterator().next()).orElseThrow().getLegacySlot();
            if (claimant == LegacySlot.APPLICANT1) {
                return specified ? "claimant1ClaimResponseTypeForSpec" : prefix + "ClaimResponseType";
            }
            if (claimant == LegacySlot.APPLICANT2) {
                return specified ? "claimant2ClaimResponseTypeForSpec" : prefix + "ClaimResponseTypeToApplicant2";
            }
        }
        return prefix + (specified ? "ClaimResponseTypeForSpec" : "ClaimResponseType");
    }

    /** Whether the line's defendant has more than one line on the claim, because its claimants were split. */
    private static boolean split(CaseGraph graph, ClaimLineEntity line) {
        return graph.lines(line.getClaimId()).stream()
            .filter(l -> l.getDefendantClaimPartyId().equals(line.getDefendantClaimPartyId()))
            .count() > 1;
    }

    /**
     * The line whose dates and answer the defendant's own numbered fields carry: its only line, or the line with the
     * first claimant when the claimants were split. Without this the fields would come from whichever line sorts last.
     */
    private static boolean primary(CaseGraph graph, ClaimLineEntity line) {
        return !split(graph, line) || graph.claimantPartyIds(line).stream()
            .map(id -> graph.party(id).orElseThrow().getLegacySlot())
            .anyMatch(slot -> slot == LegacySlot.APPLICANT1);
    }

    private static Optional<ClaimEntity> original(CaseGraph graph) {
        List<ClaimEntity> originals = graph.claims().stream().filter(c -> c.getKind() == ClaimKind.ORIGINAL).toList();
        return originals.size() == 1 ? Optional.of(originals.getFirst()) : Optional.empty();
    }

    private static Optional<PartyEntity> slot(CaseGraph graph, LegacySlot slot) {
        return graph.parties().stream().filter(p -> p.getLegacySlot() == slot).findFirst();
    }

    private static String field(LegacySlot slot) {
        return switch (slot) {
            case APPLICANT1 -> "applicant1";
            case APPLICANT2 -> "applicant2";
            case RESPONDENT1 -> "respondent1";
            case RESPONDENT2 -> "respondent2";
        };
    }

    private static String yesNo(boolean value) {
        return value ? "Yes" : "No";
    }
}
