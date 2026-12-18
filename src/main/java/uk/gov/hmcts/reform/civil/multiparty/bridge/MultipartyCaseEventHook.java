package uk.gov.hmcts.reform.civil.multiparty.bridge;

import java.time.LocalDate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.CaseEventContext;
import uk.gov.hmcts.ccd.sdk.CaseEventHook;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.migration.LegacyBackfill;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * Lets a case's parties and claim lines follow every event saved on it, when
 * {@code multiparty.record-events.enabled} is on. The runtime calls this in the event's transaction, under the case
 * lock and before it takes the event's snapshot, so the tables and the case change together or not at all.
 *
 * <p>A case gets its rows the first time a defendant responds. From then on every event copies the numbered fields
 * it may have changed into the tables, takes any new response on the defendant's own line, and logs any numbered
 * field that would read differently from the tables than from the stored case.
 */
@Slf4j
@Component
@Profile("!contract-test")
@ConditionalOnProperty(name = {"civil.decentralised.enabled", "multiparty.record-events.enabled"},
    havingValue = "true")
@RequiredArgsConstructor
public class MultipartyCaseEventHook implements CaseEventHook {

    private static final List<String> RESPONSE_FIELDS = List.of(
        "ResponseDate", "ClaimResponseType", "ClaimResponseTypeForSpec", "ClaimResponseTypeToApplicant2");
    /** A 2v1 defendant's answer to each claimant, when it answered them apart. */
    private static final List<String> PER_CLAIMANT_RESPONSE_FIELDS = List.of(
        "claimant1ClaimResponseTypeForSpec", "claimant2ClaimResponseTypeForSpec");
    /**
     * Events whose submit handler writes the tables itself and leaves the case data as it was. Copying the numbered
     * fields after one of them would put back the values the action has just changed, such as a response deadline
     * after an agreed extension, because the stored case still holds the values from before.
     */
    private static final String SERVICE_OWNED_EVENT_PREFIX = "ext:";

    private final CaseGraphLoader loader;
    private final CaseGraphStore store;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    @Override
    public void afterCaseEvent(CaseEventContext event) {
        if (!CASE_TYPE.equals(event.caseType()) || event.eventId().startsWith(SERVICE_OWNED_EVENT_PREFIX)) {
            return;
        }
        CaseGraph graph = loader.load(event.caseReference());
        boolean converting = graph.isEmpty();
        if (converting && !LegacyEventReplay.EVENTS.contains(event.eventId())) {
            return;
        }
        Map<String, Object> row = jdbc.queryForMap(
            "select state, data::text as data from ccd.case_data where reference = ?", event.caseReference());
        Map<String, Object> stored = data((String) row.get("data"));
        if (converting) {
            // Converted as the case stood before anyone responded, so each response is then taken on its own line.
            graph = LegacyBackfill.convert(event.caseReference(), (String) row.get("state"), unanswered(stored))
                .graph();
            // A defendant who answered two claimants differently gets a line for each before either answer is taken.
            LegacyBackfill.separateClaimantsAnsweredDifferently(graph, stored);
        } else {
            LegacySlotSync.copy(graph, stored, LocalDate.now());
        }
        List<String> done = LegacyEventReplay.apply(graph, event.eventId(), stored);
        store.save(graph);

        List<String> differences = LegacySlotSync.differences(graph, stored);
        log.info("Multiparty rows after {} on case {}: {}; numbered fields that differ from the case: {}",
                 event.eventId(), event.caseReference(), done, differences);
    }

    private static Map<String, Object> unanswered(Map<String, Object> stored) {
        Map<String, Object> copy = new HashMap<>(stored);
        for (String slot : List.of("respondent1", "respondent2")) {
            RESPONSE_FIELDS.forEach(field -> copy.remove(slot + field));
        }
        PER_CLAIMANT_RESPONSE_FIELDS.forEach(copy::remove);
        return copy;
    }

    private Map<String, Object> data(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Case data is not JSON", e);
        }
    }
}
