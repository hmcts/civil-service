package uk.gov.hmcts.reform.civil.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.reform.civil.service.Time;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The judgment buffer compares {@code joDJCreatedDate} with the UK calendar date of the run. Both come from
 * {@link Time}, so they must be Europe/London local time whatever the default timezone of the JVM (pod) is.
 */
@Isolated
class TimeConfigurationTest {

    private static final ZoneId LONDON = ZoneId.of("Europe/London");

    private final TimeZone originalDefaultTimeZone = TimeZone.getDefault();

    @AfterEach
    void restoreDefaultTimeZone() {
        TimeZone.setDefault(originalDefaultTimeZone);
    }

    @ParameterizedTest(name = "JVM default timezone {0}")
    @ValueSource(strings = {"UTC", "Europe/London", "America/Los_Angeles", "Asia/Tokyo", "Pacific/Kiritimati"})
    void shouldReturnLondonLocalTimeWhateverTheJvmDefaultTimezoneIs(String jvmTimeZone) {
        TimeZone.setDefault(TimeZone.getTimeZone(jvmTimeZone));
        Time time = new TimeConfiguration().currentTime();

        LocalDateTime before = LocalDateTime.now(LONDON).minusSeconds(5);
        LocalDateTime now = time.now();
        LocalDateTime after = LocalDateTime.now(LONDON).plusSeconds(5);

        assertThat(now).isBetween(before, after);
    }
}
