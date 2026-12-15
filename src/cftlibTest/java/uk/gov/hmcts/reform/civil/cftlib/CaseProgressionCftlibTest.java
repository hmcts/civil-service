package uk.gov.hmcts.reform.civil.cftlib;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Single events on a case progression case, each on its own copy of the case {@link UnspecFastTrackJourney} made.
 */
class CaseProgressionCftlibTest extends UnspecFastTrackJourney {

    @Test
    void copyOfTheJourneysCaseTakesTheNextEventFromTheSameUsers() {
        long reference = copyAt(Checkpoint.JUDICIAL_REFERRAL);

        assertThat(caseState(reference)).isEqualTo("JUDICIAL_REFERRAL");
        assertThat(caseEvents(reference)).contains("CREATE_CLAIM", "CLAIMANT_RESPONSE");
        // A copy has none of the original's tasks: they belong to the original's reference.
        assertThat(tasks(reference)).isEmpty();

        ccd().submit(user(JUDGE), "CIVIL", reference, "CREATE_SDO", answers().to("CREATE_SDO"));

        awaitFinished(reference, "CREATE_SDO", "CASE_PROGRESSION");
        awaitTask(reference, "ScheduleHMCHearing ADMIN UNASSIGNED");
        // The journey's own case, and its other copies, are as they were.
        assertThat(caseState(copyAt(Checkpoint.JUDICIAL_REFERRAL))).isEqualTo("JUDICIAL_REFERRAL");
    }

    @Test
    void refusesAnAnswerToAFieldTheJudgeWasNotShown() {
        long reference = copyAt(Checkpoint.JUDICIAL_REFERRAL);
        Map<String, Object> answers = new LinkedHashMap<>(answers().to("CREATE_SDO"));
        // A small claims direction, on a page ExUI shows only for the small claims track.
        answers.put("smallClaimsMethodInPerson", Map.of("value", Map.of("code", "x", "label", "x")));

        assertThatThrownBy(() -> ccd().submit(user(JUDGE), "CIVIL", reference, "CREATE_SDO", answers))
            .isInstanceOf(AssertionError.class)
            .hasMessageContaining("smallClaimsMethodInPerson is hidden");
        assertThat(caseState(reference)).isEqualTo("JUDICIAL_REFERRAL");
    }
}
