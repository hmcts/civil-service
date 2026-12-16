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
