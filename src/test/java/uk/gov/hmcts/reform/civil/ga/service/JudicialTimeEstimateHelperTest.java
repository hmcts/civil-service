package uk.gov.hmcts.reform.civil.ga.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.reform.civil.enums.dq.GAHearingDuration;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.model.genapplication.GAJudgesHearingListGAspec;
import uk.gov.hmcts.reform.civil.sampledata.GeneralApplicationCaseDataBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.ga.service.JudicialTimeEstimateHelper.WHOLE_NUMBER_TIME_ESTIMATE_ERROR;

public class JudicialTimeEstimateHelperTest {

    private JudicialTimeEstimateHelper timeEstimateHelper;

    @BeforeEach
    void setUp() {
        timeEstimateHelper = new JudicialTimeEstimateHelper();
    }

    @Test
    void whenJudgeSpecifiesOption_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.MINUTES_15))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("15 minutes");
    }

    @Test
    void whenJudgeSpecifiesAllTimeFields_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateDays("2")
                                        .setJudicialTimeEstimateHours("2")
                                        .setJudicialTimeEstimateMinutes("30"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("2 days, 2 hours and 30 minutes");
    }

    @Test
    void whenJudgeSpecifiesDayAndMinutes_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateDays("1")
                                        .setJudicialTimeEstimateMinutes("30"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("1 day and 30 minutes");
    }

    @Test
    void whenJudgeSpecifiesDaysAndHours_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateDays("2")
                                        .setJudicialTimeEstimateHours("6"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("2 days and 6 hours");
    }

    @Test
    void whenJudgeSpecifiesHoursAndMinutes_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateHours("2")
                                        .setJudicialTimeEstimateMinutes("30"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("2 hours and 30 minutes");
    }

    @Test
    void whenJudgeSpecifiesDays_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateDays("3"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("3 days");
    }

    @Test
    void whenJudgeSpecifiesHours_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateHours("6"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("6 hours");
    }

    @Test
    void whenJudgeSpecifiesMinutes_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateMinutes("45"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("45 minutes");
    }

    @Test
    void whenJudgeSpecifiesSingleDayHourAndMinute_ShouldGetSingularHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER)
                                        .setJudicialTimeEstimateDays("1")
                                        .setJudicialTimeEstimateHours("1")
                                        .setJudicialTimeEstimateMinutes("1"))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("1 day, 1 hour and 1 minute");
    }

    @Test
    void whenJudgeSpecifiesOtherWithNoCustomTimeFields_ShouldGetZeroMinutesEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build();
        caseData = caseData.copy()
            .judicialListForHearing(new GAJudgesHearingListGAspec()
                                        .setJudicialTimeEstimate(GAHearingDuration.OTHER))
            .build();

        String timeEstimate = timeEstimateHelper.getEstimatedHearingLength(caseData);

        assertThat(timeEstimate).isEqualTo("0 minutes");
    }

    private static GAJudgesHearingListGAspec otherEstimate(String days, String hours, String minutes) {
        return new GAJudgesHearingListGAspec()
            .setJudicialTimeEstimate(GAHearingDuration.OTHER)
            .setJudicialTimeEstimateDays(days)
            .setJudicialTimeEstimateHours(hours)
            .setJudicialTimeEstimateMinutes(minutes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5", "-1", "1,5", "one"})
    void whenAnyCustomPartIsNotAWholeNumber_ShouldReturnError(String hours) {
        assertThat(timeEstimateHelper.validateCustomEstimate(otherEstimate(null, hours, "30")))
            .containsExactly(WHOLE_NUMBER_TIME_ESTIMATE_ERROR);
        assertThat(timeEstimateHelper.validateCustomEstimate(otherEstimate(hours, null, null)))
            .containsExactly(WHOLE_NUMBER_TIME_ESTIMATE_ERROR);
        assertThat(timeEstimateHelper.validateCustomEstimate(otherEstimate(null, null, hours)))
            .containsExactly(WHOLE_NUMBER_TIME_ESTIMATE_ERROR);
    }

    @Test
    void whenCustomPartsAreWholeNumbersOrBlank_ShouldReturnNoError() {
        assertThat(timeEstimateHelper.validateCustomEstimate(otherEstimate("2", "", " 30 "))).isEmpty();
        assertThat(timeEstimateHelper.validateCustomEstimate(otherEstimate(null, "0", null))).isEmpty();
    }

    @Test
    void whenEstimateIsNotOther_ShouldNotCheckCustomParts() {
        GAJudgesHearingListGAspec listForHearing = otherEstimate(null, "1.5", null)
            .setJudicialTimeEstimate(GAHearingDuration.HOUR_1);

        assertThat(timeEstimateHelper.validateCustomEstimate(listForHearing)).isEmpty();
        assertThat(timeEstimateHelper.validateCustomEstimate(null)).isEmpty();
    }

    @Test
    void whenCustomPartHasSurroundingSpaces_ShouldGetHearingEstimateText() {
        GeneralApplicationCaseData caseData = GeneralApplicationCaseDataBuilder.builder().build().copy()
            .judicialListForHearing(otherEstimate(null, " 1 ", "30"))
            .build();

        assertThat(timeEstimateHelper.getEstimatedHearingLength(caseData)).isEqualTo("1 hour and 30 minutes");
    }
}
