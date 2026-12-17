package uk.gov.hmcts.reform.civil.service.search.calculator;

import lombok.AllArgsConstructor;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.bankholidays.WorkingDayIndicator;

import java.time.LocalDate;

import static java.util.Objects.requireNonNull;

@Component
@AllArgsConstructor
public class SearchDateTimeCalculator {

    private final WorkingDayIndicator workingDayIndicator;

    /**
     * Returns the latest request date R such that the {@code workingDays}-th working day after R
     * is on or before the given run date. Weekends and bank holidays are not working days.
     *
     * <p>A request made on calendar day R (at any time of day) is released by the run on the
     * {@code workingDays}-th working day after R, so every request dated on or before the returned
     * date is releasable on {@code runDate}.</p>
     */
    public LocalDate latestRequestDateReleasableOn(LocalDate runDate, int workingDays) {
        requireNonNull(runDate);

        // 1st working day on or before the run date
        LocalDate day = workingDayIndicator.getPreviousWorkingDay(runDate);
        for (int i = 1; i < workingDays; i++) {
            // next earlier working day
            day = workingDayIndicator.getPreviousWorkingDay(day.minusDays(1));
        }
        return day.minusDays(1);
    }
}
