package uk.gov.hmcts.reform.civil.service.search.judgementbuffer;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import uk.gov.hmcts.reform.civil.bankholidays.NonWorkingDaysCollection;
import uk.gov.hmcts.reform.civil.bankholidays.PublicHolidaysCollection;
import uk.gov.hmcts.reform.civil.bankholidays.WorkingDayIndicator;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.search.PageToken;
import uk.gov.hmcts.reform.civil.service.DeadlinesCalculator;
import uk.gov.hmcts.reform.civil.service.search.calculator.SearchDateTimeCalculator;
import uk.gov.hmcts.reform.civil.service.search.common.CommonQueryConstructs;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.enums.CaseState.JUDGMENT_REQUESTED;

/**
 * Component test of the whole judgment buffer release rule, without mocking any of the collaborators that
 * decide <em>which</em> cases are released: the real {@link JudgementBufferExpiredQueryProvider}, the real
 * {@link SearchDateTimeCalculator} and a real {@link WorkingDayIndicator} (only the bank holiday data is faked).
 *
 * <p>The query the provider generates is evaluated against simulated cases, the way Elasticsearch would, so the
 * tests describe the behaviour the scheduler has in production: "a judgment requested on calendar day R is
 * entered by the 02:00 run on the 3rd working day after R".</p>
 */
class JudgementBufferReleaseScheduleTest {

    private static final String RANGE_POINTER = "/query/bool/should/0/bool/must/0/range/data.joDJCreatedDate";
    private static final String STATE_POINTER = "/query/bool/should/0/bool/must/1/bool/must/0/match/state/query";
    private static final LocalTime RUN_TIME = LocalTime.of(2, 0);
    private static final List<LocalTime> REQUEST_TIMES = List.of(
        LocalTime.MIDNIGHT,
        LocalTime.of(0, 30),
        LocalTime.of(1, 1),
        LocalTime.of(1, 59, 59),
        LocalTime.of(2, 0),
        LocalTime.NOON,
        LocalTime.of(23, 30),
        LocalTime.of(23, 59, 59, 999_999_000)
    );

    private final ObjectMapper objectMapper = ObjectMapperFactory.instance();
    private final AtomicReference<LocalDateTime> clock = new AtomicReference<>();
    private final Map<LocalDateTime, JsonNode> queriesByRunTime = new HashMap<>();

    private JudgementBufferExpiredQueryProvider provider;
    private WorkingDayIndicator workingDayIndicator;
    private DeadlinesCalculator deadlinesCalculator;

    @BeforeEach
    void setUp() {
        // England and Wales bank holidays over Christmas and New Year 2026
        PublicHolidaysCollection publicHolidaysCollection = mock(PublicHolidaysCollection.class);
        when(publicHolidaysCollection.getPublicHolidays()).thenReturn(Set.of(
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 28),
            LocalDate.of(2027, 1, 1)
        ));
        NonWorkingDaysCollection nonWorkingDaysCollection = mock(NonWorkingDaysCollection.class);

        workingDayIndicator = new WorkingDayIndicator(publicHolidaysCollection, nonWorkingDaysCollection);
        deadlinesCalculator = new DeadlinesCalculator(workingDayIndicator);
        provider = new JudgementBufferExpiredQueryProvider(
            new CommonQueryConstructs(),
            new SearchDateTimeCalculator(workingDayIndicator),
            clock::get
        );
    }

    @ParameterizedTest(name = "request {0}, 02:00 run on {1} -> released={2}")
    @MethodSource("firstLiveRunAndNextAffectedRuns")
    void shouldReplayFirstLiveRunAndNextAffectedRuns(LocalDateTime requested, LocalDate runDate, boolean expectedReleased) {
        assertThat(isSelected(queryForRunOn(runDate), requested, JUDGMENT_REQUESTED)).isEqualTo(expectedReleased);
    }

    @ParameterizedTest(name = "request on {0} is first released by the run on {1}")
    @MethodSource("approvedEntryDates")
    void shouldMatchApprovedDateTableWhateverTimeOfDayTheRequestIsMade(LocalDate requestDate, LocalDate entryDate) {
        for (LocalTime requestTime : REQUEST_TIMES) {
            LocalDateTime requested = requestDate.atTime(requestTime);

            for (LocalDate runDate = requestDate; runDate.isBefore(entryDate); runDate = runDate.plusDays(1)) {
                assertThat(isSelected(queryForRunOn(runDate), requested, JUDGMENT_REQUESTED))
                    .as("request %s must not be released by the run on %s", requested, runDate)
                    .isFalse();
            }
            assertThat(isSelected(queryForRunOn(entryDate), requested, JUDGMENT_REQUESTED))
                .as("request %s must be released by the run on %s", requested, entryDate)
                .isTrue();
        }
    }

    @ParameterizedTest(name = "request on {0}")
    @MethodSource("requestDatesAroundChristmasAndNewYear")
    void shouldReleaseOnFirstRunOfThirdWorkingDayAfterRequestAndStayReleased(LocalDate requestDate) {
        LocalDate expectedFirstRelease = deadlinesCalculator.plusWorkingDays(requestDate, 3);
        assertThat(workingDayIndicator.isWorkingDay(expectedFirstRelease)).isTrue();

        for (LocalTime requestTime : REQUEST_TIMES) {
            LocalDateTime requested = requestDate.atTime(requestTime);

            for (LocalDate runDate = requestDate; !runDate.isAfter(requestDate.plusDays(14)); runDate = runDate.plusDays(1)) {
                assertThat(isSelected(queryForRunOn(runDate), requested, JUDGMENT_REQUESTED))
                    .as("request %s, run on %s (first release is %s)", requested, runDate, expectedFirstRelease)
                    .isEqualTo(!runDate.isBefore(expectedFirstRelease));
            }
        }
    }

    @Test
    void shouldReleaseNothingNewOnNonWorkingRunDates() {
        LocalDate from = LocalDate.of(2026, 11, 16);
        LocalDate to = LocalDate.of(2027, 1, 15);

        for (LocalDate runDate = from; !runDate.isAfter(to); runDate = runDate.plusDays(1)) {
            if (!workingDayIndicator.isWorkingDay(runDate)) {
                assertThat(upperBoundForRunOn(runDate))
                    .as("run on non-working day %s", runDate)
                    .isEqualTo(upperBoundForRunOn(runDate.minusDays(1)));
            }
        }
    }

    @ParameterizedTest(name = "run at {0} sends upper bound {1}")
    @CsvSource({
        // Tue 1 Dec 2026: only requests up to and including Thu 26 Nov, at any time of the run day
        "2026-12-01T00:00:01, 2026-11-27T00:00:00",
        "2026-12-01T01:59:59, 2026-11-27T00:00:00",
        "2026-12-01T02:00:00, 2026-11-27T00:00:00",
        "2026-12-01T02:00:05, 2026-11-27T00:00:00",
        "2026-12-01T03:00:00, 2026-11-27T00:00:00",
        "2026-12-01T12:00:00, 2026-11-27T00:00:00",
        "2026-12-01T23:59:59, 2026-11-27T00:00:00",
        // Mon 6 Jul 2026 is in British Summer Time: the same UK calendar date whether the run is at 02:00 or 03:00
        "2026-07-06T00:30:00, 2026-07-02T00:00:00",
        "2026-07-06T02:00:00, 2026-07-02T00:00:00",
        "2026-07-06T03:00:00, 2026-07-02T00:00:00",
        "2026-07-06T23:59:59, 2026-07-02T00:00:00",
        // Christmas and New Year 2026
        "2026-12-26T02:00:00, 2026-12-22T00:00:00",
        "2026-12-31T02:00:00, 2026-12-29T00:00:00",
        "2027-01-06T02:00:00, 2027-01-04T00:00:00"
    })
    void shouldUseSameUpperBoundWhateverTimeOfDayTheRunStarts(LocalDateTime runTime, String expectedUpperBound) {
        assertThat(queryForRunAt(runTime).at(RANGE_POINTER).get("lt").asText()).isEqualTo(expectedUpperBound);
    }

    @Test
    void shouldOnlySelectJudgmentRequestedCases() {
        JsonNode query = queryForRunOn(LocalDate.of(2026, 12, 2));
        LocalDateTime requestedLongAgo = LocalDateTime.of(2026, 11, 1, 12, 0);

        for (CaseState state : CaseState.values()) {
            assertThat(isSelected(query, requestedLongAgo, state))
                .as("case in state %s", state)
                .isEqualTo(state == JUDGMENT_REQUESTED);
        }
    }

    @Test
    void shouldStillSelectCasesThatWereOverdueBeforeTheRun() {
        // e.g. runs that were skipped while the judgment-buffer flag was off: the upper bound only moves forward
        LocalDate runDate = LocalDate.of(2026, 12, 8);
        LocalDateTime requested = LocalDateTime.of(2026, 11, 23, 12, 0);

        assertThat(isSelected(queryForRunOn(runDate), requested, JUDGMENT_REQUESTED)).isTrue();
    }

    private String upperBoundForRunOn(LocalDate runDate) {
        return queryForRunOn(runDate).at(RANGE_POINTER).get("lt").asText();
    }

    private JsonNode queryForRunOn(LocalDate runDate) {
        return queryForRunAt(runDate.atTime(RUN_TIME));
    }

    private JsonNode queryForRunAt(LocalDateTime runTime) {
        return queriesByRunTime.computeIfAbsent(runTime, this::buildQuery);
    }

    private JsonNode buildQuery(LocalDateTime runTime) {
        clock.set(runTime);
        try {
            return objectMapper.readTree(provider.getPaginatedQuery(PageToken.initial(), 50).getJsonString(objectMapper));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Evaluates the generated query against a case the way Elasticsearch would: the case must be in the
     * requested state and its {@code joDJCreatedDate} must be strictly before the {@code lt} bound.
     */
    private static boolean isSelected(JsonNode query, LocalDateTime requested, CaseState state) {
        JsonNode range = query.at(RANGE_POINTER);
        assertThat(range.isMissingNode()).as("range clause on data.joDJCreatedDate").isFalse();
        assertThat(range.has("lte")).as("inclusive upper bound").isFalse();

        // Elasticsearch date fields keep millisecond resolution
        LocalDateTime stored = requested.truncatedTo(ChronoUnit.MILLIS);
        boolean beforeUpperBound = stored.isBefore(LocalDateTime.parse(range.get("lt").asText()));
        boolean stateMatches = state.name().equals(query.at(STATE_POINTER).asText());
        return beforeUpperBound && stateMatches;
    }

    private static LocalDate date(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    private static Arguments requestedAndEntered(LocalDate requestDate, LocalDate entryDate) {
        return Arguments.of(requestDate, entryDate);
    }

    private static Stream<Arguments> firstLiveRunAndNextAffectedRuns() {
        LocalDate tuesday1Dec = date(2026, 12, 1);
        LocalDate wednesday2Dec = date(2026, 12, 2);
        LocalDate tuesday8Dec = date(2026, 12, 8);
        LocalDate wednesday9Dec = date(2026, 12, 9);

        return Stream.of(
            // Tue 1 Dec 02:00 (the first live run): only requests up to Thu 26 Nov are entered
            Arguments.of(LocalDateTime.of(2026, 11, 23, 12, 0), tuesday1Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 25, 23, 59, 59), tuesday1Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 26, 0, 30), tuesday1Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 26, 19, 0), tuesday1Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 26, 23, 59, 59, 999_999_000), tuesday1Dec, true),
            // ...and the Friday, Saturday and early Sunday requests that were wrongly entered that day wait
            Arguments.of(LocalDateTime.of(2026, 11, 27, 0, 5), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 27, 12, 0), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 27, 23, 30), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 28, 10, 0), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 28, 23, 30), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 29, 0, 0), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 29, 1, 1), tuesday1Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 29, 12, 0), tuesday1Dec, false),
            // Wed 2 Dec 02:00: the Friday, Saturday and Sunday requests are entered, Monday's are not
            Arguments.of(LocalDateTime.of(2026, 11, 27, 0, 5), wednesday2Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 27, 12, 0), wednesday2Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 28, 10, 0), wednesday2Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 29, 1, 1), wednesday2Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 29, 23, 59, 59, 999_999_000), wednesday2Dec, true),
            Arguments.of(LocalDateTime.of(2026, 11, 30, 0, 0), wednesday2Dec, false),
            Arguments.of(LocalDateTime.of(2026, 11, 30, 12, 0), wednesday2Dec, false),
            // Tue 8 Dec 02:00 (next affected run): releases Thursday 3 Dec requests and earlier only
            Arguments.of(LocalDateTime.of(2026, 12, 3, 23, 59, 59), tuesday8Dec, true),
            Arguments.of(LocalDateTime.of(2026, 12, 4, 0, 0), tuesday8Dec, false),
            Arguments.of(LocalDateTime.of(2026, 12, 5, 12, 0), tuesday8Dec, false),
            Arguments.of(LocalDateTime.of(2026, 12, 6, 1, 0), tuesday8Dec, false),
            // Wed 9 Dec 02:00: Friday 4 Dec to Sunday 6 Dec requests are entered
            Arguments.of(LocalDateTime.of(2026, 12, 4, 0, 0), wednesday9Dec, true),
            Arguments.of(LocalDateTime.of(2026, 12, 6, 23, 59, 59), wednesday9Dec, true),
            Arguments.of(LocalDateTime.of(2026, 12, 7, 0, 0), wednesday9Dec, false)
        );
    }

    /**
     * Hard-coded from the approved table in DTSCCI-3663 AC1 and the Christmas/New Year examples in the ticket,
     * so they do not depend on the production calculation.
     */
    private static Stream<Arguments> approvedEntryDates() {
        return Stream.of(
            // the approved table (Mon 23 Nov to Sun 29 Nov 2026)
            requestedAndEntered(date(2026, 11, 23), date(2026, 11, 26)),
            requestedAndEntered(date(2026, 11, 24), date(2026, 11, 27)),
            requestedAndEntered(date(2026, 11, 25), date(2026, 11, 30)),
            requestedAndEntered(date(2026, 11, 26), date(2026, 12, 1)),
            requestedAndEntered(date(2026, 11, 27), date(2026, 12, 2)),
            requestedAndEntered(date(2026, 11, 28), date(2026, 12, 2)),
            requestedAndEntered(date(2026, 11, 29), date(2026, 12, 2)),
            // the following week, including the next affected Tuesday run
            requestedAndEntered(date(2026, 11, 30), date(2026, 12, 3)),
            requestedAndEntered(date(2026, 12, 3), date(2026, 12, 8)),
            requestedAndEntered(date(2026, 12, 4), date(2026, 12, 9)),
            requestedAndEntered(date(2026, 12, 5), date(2026, 12, 9)),
            requestedAndEntered(date(2026, 12, 6), date(2026, 12, 9)),
            // Christmas 2026: a request on Tue 22 Dec is entered on Tue 29 Dec, not Thu 24 Dec
            requestedAndEntered(date(2026, 12, 21), date(2026, 12, 24)),
            requestedAndEntered(date(2026, 12, 22), date(2026, 12, 29)),
            requestedAndEntered(date(2026, 12, 23), date(2026, 12, 30)),
            // Thu 24 Dec to Mon 28 Dec are entered on Thu 31 Dec, not Wed 30 Dec
            requestedAndEntered(date(2026, 12, 24), date(2026, 12, 31)),
            requestedAndEntered(date(2026, 12, 25), date(2026, 12, 31)),
            requestedAndEntered(date(2026, 12, 26), date(2026, 12, 31)),
            requestedAndEntered(date(2026, 12, 27), date(2026, 12, 31)),
            requestedAndEntered(date(2026, 12, 28), date(2026, 12, 31)),
            requestedAndEntered(date(2026, 12, 29), date(2027, 1, 4)),
            requestedAndEntered(date(2026, 12, 30), date(2027, 1, 5)),
            // Thu 31 Dec to Sun 3 Jan are entered on Wed 6 Jan, not Tue 5 Jan
            requestedAndEntered(date(2026, 12, 31), date(2027, 1, 6)),
            requestedAndEntered(date(2027, 1, 1), date(2027, 1, 6)),
            requestedAndEntered(date(2027, 1, 2), date(2027, 1, 6)),
            requestedAndEntered(date(2027, 1, 3), date(2027, 1, 6)),
            requestedAndEntered(date(2027, 1, 4), date(2027, 1, 7))
        );
    }

    private static Stream<LocalDate> requestDatesAroundChristmasAndNewYear() {
        return date(2026, 11, 16).datesUntil(date(2027, 1, 16));
    }
}
