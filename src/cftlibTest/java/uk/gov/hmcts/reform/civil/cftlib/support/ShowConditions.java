package uk.gov.hmcts.reform.civil.cftlib.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The show conditions of every event's fields, read from civil-ccd-definition's JSON, to check that a test submits
 * only what ExUI would have shown the user.
 *
 * <p>A test that submits an event through CCD's API can send any field. In ExUI the user sees a field only when its
 * own show condition and its page's both hold for the answers given so far, so a test that sends a hidden field is
 * testing a form nobody could have filled in. {@link #notShown} names those fields.
 *
 * <p>It judges an event's top-level fields. It doesn't look inside complex types, whose members have show conditions
 * of their own.
 */
public final class ShowConditions {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private record FieldConditions(String field, String page, String fieldCondition, boolean readOnly,
                                   boolean retained) {
    }

    private record Event(List<FieldConditions> fields, Map<String, String> pageConditions,
                         Map<String, Map<Integer, Integer>> pageOrder) {
    }

    // By case type and event id.
    private final Map<String, Event> events = new HashMap<>();
    private final Map<String, ShowCondition> parsed = new HashMap<>();

    private ShowConditions() {
    }

    /**
     * Reads each case type's CaseEventToFields sheets from a folder of JSON definitions, such as civil-ccd-definition's
     * ccd-definition. It leaves out the production-only sheets, as the local stack's import does.
     */
    public static ShowConditions fromDefinitions(Path definitions) {
        var conditions = new ShowConditions();
        try (Stream<Path> files = Files.find(definitions, 3, (path, attributes) ->
            path.getParent().getFileName().toString().equals("CaseEventToFields")
                && path.getFileName().toString().endsWith(".json")
                && !path.getFileName().toString().endsWith("-prod.json"))) {
            files.sorted().forEach(conditions::read);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (conditions.events.isEmpty()) {
            throw new IllegalStateException("No CaseEventToFields sheets under " + definitions);
        }
        return conditions;
    }

    private void read(Path file) {
        try {
            for (JsonNode row : MAPPER.readTree(file.toFile())) {
                Event event = events.computeIfAbsent(
                    key(row.path("CaseTypeID").asText(), row.path("CaseEventID").asText()),
                    key -> new Event(new ArrayList<>(), new HashMap<>(), new HashMap<>()));
                String page = row.path("PageID").asText("");
                event.fields().add(new FieldConditions(
                    row.path("CaseFieldID").asText(), page, row.path("FieldShowCondition").asText(""),
                    row.path("DisplayContext").asText("").equalsIgnoreCase("READONLY"),
                    row.path("RetainHiddenValue").asText("").toUpperCase().startsWith("Y")));
                event.pageOrder().computeIfAbsent(page, key -> new HashMap<>())
                    .merge(row.path("PageDisplayOrder").asInt(0), 1, Integer::sum);
                // A page's condition is written on one of its rows.
                String pageCondition = row.path("PageShowCondition").asText("");
                if (!pageCondition.isBlank()) {
                    event.pageConditions().put(page, pageCondition);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The event's fields ExUI shows for this case data: those whose own condition and whose page's both hold.
     */
    public Set<String> shownFields(String caseType, String event, Map<String, Object> data) {
        Event definition = event(caseType, event);
        Set<String> shown = new LinkedHashSet<>();
        for (FieldConditions field : definition.fields()) {
            if (holds(definition.pageConditions().get(field.page()), data) && holds(field.fieldCondition(), data)) {
                shown.add(field.field());
            }
        }
        return shown;
    }

    /**
     * The event's pages, in the order ExUI takes the user through them.
     */
    public List<String> pages(String caseType, String event) {
        Event definition = event(caseType, event);
        // The definitions give some pages more than one order: the page is where most of its fields say it is.
        Map<String, Integer> order = new HashMap<>();
        definition.pageOrder().forEach((page, votes) -> order.put(page, votes.entrySet().stream()
            .max(Map.Entry.<Integer, Integer>comparingByValue()
                     .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
            .orElseThrow().getKey()));
        return order.entrySet().stream()
            .sorted(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
            .map(Map.Entry::getKey)
            .toList();
    }

    /**
     * Whether ExUI shows a page of the event for this case data.
     */
    public boolean showsPage(String caseType, String event, String page, Map<String, Object> data) {
        return holds(event(caseType, event).pageConditions().get(page), data);
    }

    /**
     * The fields on a page of the event, shown or not.
     */
    public Set<String> fieldsOn(String caseType, String event, String page) {
        Set<String> fields = new LinkedHashSet<>();
        event(caseType, event).fields().stream()
            .filter(field -> field.page().equals(page))
            .forEach(field -> fields.add(field.field()));
        return fields;
    }

    /**
     * The fields on a page of the event that the user can answer, leaving out those ExUI only displays.
     */
    public Set<String> answerableFieldsOn(String caseType, String event, String page) {
        Set<String> fields = new LinkedHashSet<>();
        event(caseType, event).fields().stream()
            .filter(field -> field.page().equals(page) && !field.readOnly())
            .forEach(field -> fields.add(field.field()));
        return fields;
    }

    /**
     * The fields on a page of the event whose values ExUI submits even while it hides them.
     */
    public Set<String> retainedFieldsOn(String caseType, String event, String page) {
        Set<String> fields = new LinkedHashSet<>();
        event(caseType, event).fields().stream()
            .filter(field -> field.page().equals(page) && field.retained())
            .forEach(field -> fields.add(field.field()));
        return fields;
    }

    private Event event(String caseType, String event) {
        Event definition = events.get(key(caseType, event));
        if (definition == null) {
            throw new IllegalArgumentException("The definitions have no fields for " + caseType + " event " + event);
        }
        return definition;
    }

    /**
     * The fields of a submission that ExUI wouldn't have shown, each with the reason. The conditions are judged
     * against the case as it would be with the submission's answers, as ExUI judges them against the form.
     *
     * @param caseData the case's data before the event
     * @param submission the data the test is about to submit
     */
    public List<String> notShown(String caseType, String event, Map<String, Object> caseData,
                                 Map<String, Object> submission) {
        Event definition = event(caseType, event);
        Set<String> shown = shownFields(caseType, event, merge(caseData, submission));
        List<String> problems = new ArrayList<>();
        for (String field : submission.keySet()) {
            if (shown.contains(field)) {
                continue;
            }
            List<FieldConditions> rows = definition.fields().stream()
                .filter(row -> row.field().equals(field)).toList();
            if (rows.isEmpty()) {
                problems.add(field + " isn't a field of " + event);
                continue;
            }
            FieldConditions row = rows.get(0);
            String pageCondition = definition.pageConditions().get(row.page());
            problems.add(field + " is hidden: "
                + (holds(pageCondition, merge(caseData, submission))
                    ? "its condition is [" + row.fieldCondition() + "]"
                    : "page " + row.page() + "'s condition is [" + pageCondition + "]"));
        }
        return problems;
    }

    private boolean holds(String condition, Map<String, Object> data) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        return parsed.computeIfAbsent(condition, ShowCondition::parse).shows(data);
    }

    private static String key(String caseType, String event) {
        return caseType + " " + event;
    }

    // The submission's answers over the case's, merging complex fields member by member.
    @SuppressWarnings("unchecked")
    static Map<String, Object> merge(Map<String, Object> under, Map<String, Object> over) {
        Map<String, Object> merged = new LinkedHashMap<>(under);
        over.forEach((name, value) -> {
            if (value instanceof Map<?, ?> && merged.get(name) instanceof Map<?, ?>) {
                merged.put(name, merge((Map<String, Object>) merged.get(name), (Map<String, Object>) value));
            } else {
                merged.put(name, value);
            }
        });
        return merged;
    }
}
