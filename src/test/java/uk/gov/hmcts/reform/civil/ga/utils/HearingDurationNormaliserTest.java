package uk.gov.hmcts.reform.civil.ga.utils;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.model.genapplication.GAHearingDetails;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HearingDurationNormaliserTest {

    private static final Long CASE_ID = 1796309111292885L;

    @Test
    void shouldRewriteDecimalZerosInRespondentResponsesAsWholeNumbers() {
        Map<String, Object> details = durations("0.0", "0.0", "0.0");
        Map<String, Object> data = caseDataWithRespondentDetails(details);

        HearingDurationNormaliser.normalise(data, CASE_ID);

        assertThat(details).containsEntry("generalAppHearingDays", "0")
            .containsEntry("generalAppHearingHours", "0")
            .containsEntry("generalAppHearingMinutes", "0");
    }

    @Test
    void shouldCarryFractionalHoursIntoMinutes() {
        Map<String, Object> details = durations(null, "1.5", "10");

        HearingDurationNormaliser.normalise(caseDataWithRespondentDetails(details), CASE_ID);

        assertThat(details).containsEntry("generalAppHearingHours", "1")
            .containsEntry("generalAppHearingMinutes", "40")
            .doesNotContainKey("generalAppHearingDays");
    }

    @Test
    void shouldRoundFractionalMinutesAndDays() {
        Map<String, Object> details = durations("1.5", null, "29.6");

        HearingDurationNormaliser.normalise(caseDataWithRespondentDetails(details), CASE_ID);

        assertThat(details).containsEntry("generalAppHearingDays", "2")
            .containsEntry("generalAppHearingMinutes", "30");
    }

    @Test
    void shouldLeaveWholeNumbersAndNonNumbersUnchanged() {
        Map<String, Object> details = durations("2", "3", "abc");

        HearingDurationNormaliser.normalise(caseDataWithRespondentDetails(details), CASE_ID);

        assertThat(details).containsEntry("generalAppHearingDays", "2")
            .containsEntry("generalAppHearingHours", "3")
            .containsEntry("generalAppHearingMinutes", "abc");
    }

    @Test
    void shouldNormaliseTheApplicantHearingDetailsToo() {
        Map<String, Object> details = durations(null, "0.0", null);
        Map<String, Object> data = new HashMap<>();
        data.put("generalAppHearingDetails", details);

        HearingDurationNormaliser.normalise(data, CASE_ID);

        assertThat(details).containsEntry("generalAppHearingHours", "0");
    }

    @Test
    void shouldIgnoreCaseDataWithoutHearingDetails() {
        Map<String, Object> data = new HashMap<>();
        data.put("respondentsResponses", List.of(Map.of("id", "1", "value", Map.of())));

        HearingDurationNormaliser.normalise(data, CASE_ID);
        HearingDurationNormaliser.normalise(null, CASE_ID);

        assertThat(data).containsOnlyKeys("respondentsResponses");
    }

    @Test
    void shouldRejectDecimalDurationsOnEntry() {
        GAHearingDetails decimal = new GAHearingDetails().setGeneralAppHearingHours("1.5");
        GAHearingDetails whole = new GAHearingDetails().setGeneralAppHearingHours("1").setGeneralAppHearingMinutes("30");

        assertThat(HearingDurationNormaliser.validateWholeNumbers(decimal))
            .containsExactly(HearingDurationNormaliser.DURATION_NOT_WHOLE_NUMBER);
        assertThat(HearingDurationNormaliser.validateWholeNumbers(whole)).isEmpty();
        assertThat(HearingDurationNormaliser.validateWholeNumbers(new GAHearingDetails())).isEmpty();
        assertThat(HearingDurationNormaliser.validateWholeNumbers(null)).isEmpty();
    }

    private static Map<String, Object> durations(String days, String hours, String minutes) {
        Map<String, Object> details = new HashMap<>();
        if (days != null) {
            details.put("generalAppHearingDays", days);
        }
        if (hours != null) {
            details.put("generalAppHearingHours", hours);
        }
        if (minutes != null) {
            details.put("generalAppHearingMinutes", minutes);
        }
        return details;
    }

    private static Map<String, Object> caseDataWithRespondentDetails(Map<String, Object> details) {
        Map<String, Object> value = new HashMap<>();
        value.put("gaHearingDetails", details);
        Map<String, Object> element = new HashMap<>();
        element.put("id", "1");
        element.put("value", value);
        List<Object> responses = new ArrayList<>();
        responses.add(element);
        Map<String, Object> data = new HashMap<>();
        data.put("respondentsResponses", responses);
        return data;
    }
}
