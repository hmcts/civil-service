package uk.gov.hmcts.reform.civil.multiparty.bridge;

import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.migration.LegacyBackfill;
import uk.gov.hmcts.reform.civil.multiparty.service.ActionNotAllowedException;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Carries what an existing event did to the numbered fields over to the claim lines. The event's own handler still
 * runs and still writes the numbered fields; this reads its result and takes the matching step on each line, so a
 * line moves when its own defendant responds and does not wait for the other defendant.
 */
public final class LegacyEventReplay {

    /** The existing events this understands: the defendant's response to an unspecified and a specified claim. */
    public static final Set<String> EVENTS = Set.of("DEFENDANT_RESPONSE", "DEFENDANT_RESPONSE_SPEC");

    private LegacyEventReplay() {
    }

    /**
     * Applies an event's result to a case's lines.
     *
     * @param after the case data the event's about-to-submit callback returned, as JSON values
     * @return what was done, one entry per line touched or refused
     */
    public static List<String> apply(CaseGraph graph, String eventId, Map<String, Object> after) {
        List<String> done = new ArrayList<>();
        if (!EVENTS.contains(eventId)) {
            return done;
        }
        ClaimEntity claim = graph.claimsInOrder().stream()
            .filter(c -> c.getKind() == ClaimKind.ORIGINAL)
            .findFirst()
            .orElse(null);
        if (claim == null) {
            return done;
        }
        CaseLedger ledger = new CaseLedger(graph);
        String typeField = "DEFENDANT_RESPONSE_SPEC".equals(eventId)
            ? "ClaimResponseTypeForSpec" : "ClaimResponseType";
        for (ClaimLineEntity line : graph.lines(claim.getId())) {
            LegacySlot slot = graph.party(graph.defendantPartyId(line)).orElseThrow().getLegacySlot();
            if (slot == null || line.getRespondedAt() != null) {
                continue;
            }
            String prefix = LegacyBackfill.field(slot);
            Object respondedAt = after.get(prefix + "ResponseDate");
            Object type = after.get(prefix + typeField);
            if (respondedAt == null || type == null) {
                continue;
            }
            try {
                ledger.act(line.getId(), LineRequest
                    .of(LineAction.RESPOND, LocalDateTime.parse(respondedAt.toString()))
                    .responding(responseType(type.toString()), null));
                done.add(prefix + " responded " + type + ": line is now " + line.getState());
            } catch (ActionNotAllowedException e) {
                done.add(prefix + " response not recorded: " + e.getMessage());
            }
        }
        return done;
    }

    /** A counterclaim is a defence with a new claim, which the existing journey takes offline. */
    private static ResponseType responseType(String legacy) {
        return "COUNTER_CLAIM".equals(legacy) ? ResponseType.FULL_DEFENCE : ResponseType.valueOf(legacy);
    }
}
