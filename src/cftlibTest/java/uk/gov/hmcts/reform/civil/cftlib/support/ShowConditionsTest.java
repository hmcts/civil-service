package uk.gov.hmcts.reform.civil.cftlib.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShowConditionsTest {

    private static final Map<String, Object> DATA = Map.of(
        "addRespondent2", "Yes",
        "track", "FAST_CLAIM",
        "flags", List.of("CAN_ANSWER_RESPONDENT_1", "BOTH"),
        "respondent1", Map.of("type", "COMPANY"),
        "court", Map.of("value", Map.of("code", "20262", "label", "Central London")),
        "blank", "");

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        addRespondent2="Yes"                                         | true
        addRespondent2 = "No"                                        | false
        addRespondent2!="No"                                         | true
        missing!="No"                                                | true
        missing="Yes"                                                | false
        missing=""                                                   | true
        blank=""                                                     | true
        addRespondent2="*"                                           | true
        missing="*"                                                  | false
        missing!="*"                                                 | true
        track="FAST*"                                                | true
        track="SMALL*"                                               | false
        respondent1.type="COMPANY"                                   | true
        respondent1.type!="COMPANY"                                  | false
        respondent1.missing.type="COMPANY"                           | false
        court="20262"                                                | true
        flags CONTAINS "BOTH"                                        | true
        flags CONTAINS "BOTH,CAN_ANSWER_RESPONDENT_1"                | true
        flags CONTAINS "CAN_ANSWER_RESPONDENT_2"                     | false
        missing CONTAINS "BOTH"                                      | false
        addRespondent2="Yes" AND track="SMALL_CLAIM"                 | false
        addRespondent2="No" OR track="FAST_CLAIM"                    | true
        addRespondent2="No" AND track="X" OR track="FAST_CLAIM"      | true
        addRespondent2="No" AND (track="X" OR track="FAST_CLAIM")    | false
        addRespondent2 ="Yes" AND (track ="X" OR track ="FAST_CLAIM")| true
        """)
    void judgesAConditionAgainstCaseData(String condition, boolean shows) {
        assertThat(ShowCondition.parse(condition).shows(DATA)).isEqualTo(shows);
    }

    @Test
    void blankConditionAlwaysShows() {
        assertThat(ShowCondition.parse(null).shows(DATA)).isTrue();
        assertThat(ShowCondition.parse("  ").shows(DATA)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        [STATE]="AWAITING"
        track="FAST_CLAIM" AND
        track
        track=FAST_CLAIM
        (track="FAST_CLAIM"
        track="FAST_CLAIM" track="X"
        """)
    void refusesAConditionItCannotRead(String condition) {
        assertThatThrownBy(() -> ShowCondition.parse(condition))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining(condition);
    }

    @Test
    void namesTheSubmittedFieldsExuiWouldNotHaveShown(@TempDir Path definitions) throws IOException {
        Path sheets = Files.createDirectories(definitions.resolve("civil/CaseEventToFields"));
        Files.writeString(sheets.resolve("Respond.json"), """
            [
              {"CaseTypeID": "CIVIL", "CaseEventID": "RESPOND", "CaseFieldID": "admits", "PageID": "Admit"},
              {"CaseTypeID": "CIVIL", "CaseEventID": "RESPOND", "CaseFieldID": "howMuch", "PageID": "Admit",
               "FieldShowCondition": "admits=\\"Part\\""},
              {"CaseTypeID": "CIVIL", "CaseEventID": "RESPOND", "CaseFieldID": "defence", "PageID": "Defence",
               "PageShowCondition": "admits!=\\"Full\\""},
              {"CaseTypeID": "CIVIL", "CaseEventID": "RESPOND", "CaseFieldID": "respondent2Defence",
               "PageID": "Defence", "FieldShowCondition": "addRespondent2=\\"Yes\\""}
            ]
            """);
        // Production-only sheets aren't imported locally.
        Files.writeString(sheets.resolve("Respond-prod.json"), """
            [{"CaseTypeID": "CIVIL", "CaseEventID": "RESPOND", "CaseFieldID": "prodOnly", "PageID": "Admit"}]
            """);
        ShowConditions conditions = ShowConditions.fromDefinitions(definitions);
        Map<String, Object> caseData = Map.of("addRespondent2", "No");

        assertThat(conditions.shownFields("CIVIL", "RESPOND", Map.of("admits", "Part")))
            .containsExactly("admits", "howMuch", "defence");
        // The conditions see the submission's own answers.
        assertThat(conditions.notShown("CIVIL", "RESPOND", caseData,
            Map.of("admits", "Part", "howMuch", "100", "defence", "None"))).isEmpty();
        assertThat(conditions.notShown("CIVIL", "RESPOND", caseData,
            Map.of("admits", "Full", "howMuch", "100", "defence", "None", "respondent2Defence", "None",
                   "prodOnly", "x", "claimFee", "1")))
            .containsExactlyInAnyOrder(
                "howMuch is hidden: its condition is [admits=\"Part\"]",
                "defence is hidden: page Defence's condition is [admits!=\"Full\"]",
                "respondent2Defence is hidden: page Defence's condition is [admits!=\"Full\"]",
                "prodOnly isn't a field of RESPOND",
                "claimFee isn't a field of RESPOND");
        assertThatThrownBy(() -> conditions.shownFields("CIVIL", "NO_SUCH_EVENT", Map.of()))
            .hasMessageContaining("NO_SUCH_EVENT");
    }

    /**
     * Every condition in the definitions the local stack imports is one this can judge, so that a definition change
     * that adds a form it can't read is seen here and not as a failure in a journey's test.
     */
    @Test
    void readsEveryShowConditionInCivilsDefinitions() throws IOException {
        Path definitions = Path.of(System.getenv("CIVIL_CFTLIB_CCD_DEFINITIONS_DIR"));
        List<String> unreadable = new ArrayList<>();
        int conditions = 0;
        try (Stream<Path> files = Files.find(definitions, 3, (path, attributes) ->
            path.getParent().getFileName().toString().equals("CaseEventToFields")
                && path.toString().endsWith(".json") && !path.toString().endsWith("-prod.json"))) {
            for (Path file : files.toList()) {
                for (JsonNode row : new ObjectMapper().readTree(file.toFile())) {
                    for (String column : List.of("FieldShowCondition", "PageShowCondition")) {
                        String condition = row.path(column).asText("");
                        if (condition.isBlank()) {
                            continue;
                        }
                        conditions++;
                        try {
                            ShowCondition.parse(condition);
                        } catch (IllegalArgumentException e) {
                            unreadable.add(file.getFileName() + ": " + e.getMessage());
                        }
                    }
                }
            }
        }
        assertThat(conditions).isGreaterThan(1000);
        assertThat(unreadable).isEmpty();
    }
}
