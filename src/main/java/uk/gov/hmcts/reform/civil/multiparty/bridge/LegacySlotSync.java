package uk.gov.hmcts.reform.civil.multiparty.bridge;

import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.migration.LegacyBackfill;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Keeps the tables in step with what existing events write to the numbered fields. While existing events still
 * write those fields, the stored case is where a change to them arrives first; copying it across after every event
 * means a read that rebuilds the fields from the tables never hides a change an existing event made.
 */
public final class LegacySlotSync {

    private LegacySlotSync() {
    }

    /** Copies each party's details, and each defendant's dates, from the stored case to the tables. */
    @SuppressWarnings("unchecked")
    public static void copy(CaseGraph graph, Map<String, Object> stored) {
        for (PartyEntity party : graph.parties()) {
            if (party.getLegacySlot() != null
                && stored.get(LegacyBackfill.field(party.getLegacySlot())) instanceof Map<?, ?> details) {
                party.setDetails((Map<String, Object>) details);
                party.setName(LegacyBackfill.name((Map<String, Object>) details));
            }
        }
        for (ClaimLineEntity line : graph.lines()) {
            LegacySlot slot = graph.party(graph.defendantPartyId(line)).orElseThrow().getLegacySlot();
            if (slot == null) {
                continue;
            }
            String prefix = LegacyBackfill.field(slot);
            LocalDateTime deadline = dateTime(stored.get(prefix + "ResponseDeadline"));
            if (deadline != null) {
                line.setResponseDeadline(deadline);
            }
            LocalDateTime acknowledged = dateTime(stored.get(prefix + "AcknowledgeNotificationDate"));
            if (acknowledged != null) {
                line.setAcknowledgedAt(acknowledged);
            }
        }
    }

    /**
     * Compares the numbered fields rebuilt from the tables with the stored case.
     *
     * @return one entry per field that differs; empty when reading from the tables would change nothing
     */
    public static List<String> differences(CaseGraph graph, Map<String, Object> stored) {
        List<String> differences = new ArrayList<>();
        LegacyProjection.project(graph).forEach((field, fromTables) -> {
            Object inCase = stored.get(field);
            // An absent second party is "No" from the tables and may be missing from the case.
            boolean absentFlag = inCase == null && "No".equals(fromTables);
            if (!absentFlag && !same(fromTables, inCase)) {
                differences.add(field);
            }
        });
        return differences;
    }

    private static boolean same(Object fromTables, Object inCase) {
        LocalDateTime left = dateTime(fromTables);
        LocalDateTime right = dateTime(inCase);
        return left != null && right != null ? left.equals(right) : Objects.equals(fromTables, inCase);
    }

    private static LocalDateTime dateTime(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            return LocalDateTime.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
