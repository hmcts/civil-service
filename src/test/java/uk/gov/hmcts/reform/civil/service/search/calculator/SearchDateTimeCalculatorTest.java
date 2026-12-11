package uk.gov.hmcts.reform.civil.service.search.calculator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import uk.gov.hmcts.reform.civil.bankholidays.NonWorkingDaysCollection;
import uk.gov.hmcts.reform.civil.bankholidays.PublicHolidaysCollection;
import uk.gov.hmcts.reform.civil.bankholidays.WorkingDayIndicator;
import uk.gov.hmcts.reform.civil.service.DeadlinesCalculator;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SearchDateTimeCalculatorTest {

    private static final int WORKING_DAYS = 3;
    private static final List<LocalTime> REQUEST_TIMES = List.of(
        LocalTime.of(0, 30),
        LocalTime.of(12, 0),
        LocalTime.of(23, 30)
    );

    private SearchDateTimeCalculator calculator;
    private DeadlinesCalculator deadlinesCalculator;

    @BeforeEach
    void setUp() {
        PublicHolidaysCollection publicHolidaysCollection = mock(PublicHolidaysCollection.class);
        when(publicHolidaysCollection.getPublicHolidays()).thenReturn(Set.of(
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 28),
            LocalDate.of(2027, 1, 1)
        ));
        NonWorkingDaysCollection nonWorkingDaysCollection = mock(NonWorkingDaysCollection.class);
        WorkingDayIndicator workingDayIndicator = new WorkingDayIndicator(publicHolidaysCollection, nonWorkingDaysCollection);

        calculator = new SearchDateTimeCalculator(workingDayIndicator);
        deadlinesCalculator = new DeadlinesCalculator(workingDayIndicator);
    }

    /**
     * Mirrors the query built by the judgment buffer: a case is selected when its request time is
     * strictly before midnight at the end of the cut-off day.
     */
    private boolean isReleasable(LocalDateTime requested, LocalDate runDate) {
        LocalDate cutoff = calculator.latestRequestDateReleasableOn(runDate, WORKING_DAYS);
        return requested.isBefore(cutoff.plusDays(1).atStartOfDay());
    }

    @ParameterizedTest(name = "request on {0} is released on {1} and not the day before")
    @MethodSource({"approvedTableNovember2026", "christmasAndNewYear2026"})
    void shouldReleaseOnApprovedDayAndNotBefore(LocalDateTime requested, LocalDate expectedEntryDate) {
        assertTrue(
            isReleasable(requested, expectedEntryDate),
            requested + " should be released on " + expectedEntryDate
        );
        assertFalse(
            isReleasable(requested, expectedEntryDate.minusDays(1)),
            requested + " should not be released on " + expectedEntryDate.minusDays(1)
        );
    }

    @ParameterizedTest(name = "run on {0} releases requests up to and including {1}")
    @MethodSource("cutoffs")
    void shouldReturnLatestReleasableRequestDate(LocalDate runDate, LocalDate expectedCutoff) {
        assertEquals(expectedCutoff, calculator.latestRequestDateReleasableOn(runDate, WORKING_DAYS));
    }

    @ParameterizedTest(name = "run on non-working day {0} has the same cut-off as the run on {1}")
    @MethodSource("nonWorkingRunDates")
    void shouldReleaseNothingNewOnNonWorkingDays(LocalDate nonWorkingRunDate, LocalDate previousWorkingRunDate) {
        assertEquals(
            calculator.latestRequestDateReleasableOn(previousWorkingRunDate, WORKING_DAYS),
            calculator.latestRequestDateReleasableOn(nonWorkingRunDate, WORKING_DAYS)
        );
    }

    @Test
    void shouldIncludeLastInstantOfCutoffDayAndExcludeMidnightOfNextDay() {
        LocalDate runDate = LocalDate.of(2026, 12, 1);

        assertTrue(isReleasable(LocalDateTime.of(2026, 11, 26, 23, 59, 59, 999_999_999), runDate));
        assertFalse(isReleasable(LocalDateTime.of(2026, 11, 27, 0, 0), runDate));
    }

    @Test
    void shouldReleaseRequestMadeBetweenMidnightAndTwoAmOnCutoffDay() {
        LocalDate runDate = LocalDate.of(2026, 12, 1);

        assertTrue(isReleasable(LocalDateTime.of(2026, 11, 26, 0, 0), runDate));
        assertTrue(isReleasable(LocalDateTime.of(2026, 11, 26, 1, 30), runDate));
    }

    @Test
    void shouldReleaseOneAmRequestOnTuesday22DecemberOnTuesday29December() {
        LocalDateTime requested = LocalDateTime.of(2026, 12, 22, 1, 0);

        assertFalse(isReleasable(requested, LocalDate.of(2026, 12, 24)));
        assertFalse(isReleasable(requested, LocalDate.of(2026, 12, 28)));
        assertTrue(isReleasable(requested, LocalDate.of(2026, 12, 29)));
    }

    @Test
    void shouldMatchPlusWorkingDaysForEveryRequestDateAndRunDate() {
        LocalDate from = LocalDate.of(2026, 11, 16);
        LocalDate to = LocalDate.of(2027, 1, 15);

        for (LocalDate runDate = from; !runDate.isAfter(to); runDate = runDate.plusDays(1)) {
            LocalDate cutoff = calculator.latestRequestDateReleasableOn(runDate, WORKING_DAYS);
            for (LocalDate requestDate = from; !requestDate.isAfter(to); requestDate = requestDate.plusDays(1)) {
                boolean expected = !deadlinesCalculator.plusWorkingDays(requestDate, WORKING_DAYS).isAfter(runDate);
                boolean actual = !requestDate.isAfter(cutoff);
                assertEquals(
                    expected,
                    actual,
                    "request date " + requestDate + ", run date " + runDate + ", cut-off " + cutoff
                );
            }
        }
    }

    @Test
    void shouldThrowNpe_whenRunDateIsNull() {
        assertThrows(NullPointerException.class, () -> calculator.latestRequestDateReleasableOn(null, WORKING_DAYS));
    }

    private static Stream<Arguments> approvedTableNovember2026() {
        return withRequestTimes(Stream.of(
            // Mon 23 Nov -> Thu 26 Nov
            Arguments.of(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 26)),
            // Tue 24 Nov -> Fri 27 Nov
            Arguments.of(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 27)),
            // Wed 25 Nov -> Mon 30 Nov
            Arguments.of(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 30)),
            // Thu 26 Nov -> Tue 1 Dec
            Arguments.of(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 1)),
            // Fri 27 Nov, Sat 28 Nov, Sun 29 Nov -> Wed 2 Dec
            Arguments.of(LocalDate.of(2026, 11, 27), LocalDate.of(2026, 12, 2)),
            Arguments.of(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 12, 2)),
            Arguments.of(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 2))
        ));
    }

    private static Stream<Arguments> christmasAndNewYear2026() {
        return withRequestTimes(Stream.of(
            Arguments.of(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 24)),
            Arguments.of(LocalDate.of(2026, 12, 22), LocalDate.of(2026, 12, 29)),
            Arguments.of(LocalDate.of(2026, 12, 23), LocalDate.of(2026, 12, 30)),
            // Thu 24 Dec to Mon 28 Dec -> Thu 31 Dec
            Arguments.of(LocalDate.of(2026, 12, 24), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2026, 12, 29), LocalDate.of(2027, 1, 4)),
            Arguments.of(LocalDate.of(2026, 12, 30), LocalDate.of(2027, 1, 5)),
            // Thu 31 Dec to Sun 3 Jan -> Wed 6 Jan
            Arguments.of(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 6)),
            Arguments.of(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 6)),
            Arguments.of(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 6)),
            Arguments.of(LocalDate.of(2027, 1, 3), LocalDate.of(2027, 1, 6)),
            Arguments.of(LocalDate.of(2027, 1, 4), LocalDate.of(2027, 1, 7))
        ));
    }

    private static Stream<Arguments> withRequestTimes(Stream<Arguments> requestDateAndEntryDate) {
        return requestDateAndEntryDate.flatMap(arguments -> {
            LocalDate requestDate = (LocalDate) arguments.get()[0];
            Object entryDate = arguments.get()[1];
            return REQUEST_TIMES.stream().map(time -> Arguments.of(requestDate.atTime(time), entryDate));
        });
    }

    private static Stream<Arguments> cutoffs() {
        return Stream.of(
            // Tue 1 Dec: only Thursday requests and earlier
            Arguments.of(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 11, 26)),
            // Wed 2 Dec: Fri, Sat and Sun requests are now released
            Arguments.of(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 11, 29)),
            Arguments.of(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 11, 25)),
            Arguments.of(LocalDate.of(2026, 12, 29), LocalDate.of(2026, 12, 22)),
            Arguments.of(LocalDate.of(2026, 12, 31), LocalDate.of(2026, 12, 28)),
            Arguments.of(LocalDate.of(2027, 1, 6), LocalDate.of(2027, 1, 3))
        );
    }

    private static Stream<Arguments> nonWorkingRunDates() {
        return Stream.of(
            // weekend
            Arguments.of(LocalDate.of(2026, 11, 28), LocalDate.of(2026, 11, 27)),
            Arguments.of(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 11, 27)),
            // Christmas bank holidays and the weekend between them
            Arguments.of(LocalDate.of(2026, 12, 25), LocalDate.of(2026, 12, 24)),
            Arguments.of(LocalDate.of(2026, 12, 26), LocalDate.of(2026, 12, 24)),
            Arguments.of(LocalDate.of(2026, 12, 27), LocalDate.of(2026, 12, 24)),
            Arguments.of(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 24)),
            // New Year bank holiday and weekend
            Arguments.of(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2027, 1, 2), LocalDate.of(2026, 12, 31)),
            Arguments.of(LocalDate.of(2027, 1, 3), LocalDate.of(2026, 12, 31))
        );
    }
}
