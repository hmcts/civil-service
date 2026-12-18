package uk.gov.hmcts.reform.civil.ga.utils;

import lombok.extern.slf4j.Slf4j;
import uk.gov.hmcts.reform.civil.model.genapplication.GAHearingDetails;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Rewrites general application hearing durations held as decimal strings ("0.0", "1.5") as whole numbers.
 *
 * <p>The duration fields are CCD Number fields, so ExUI accepts decimals. {@code respondentsResponses} is published
 * whole on the GA end-of-process events, and CCD's message publishing parses published Number values with
 * {@code Long.parseLong}, so a decimal string fails the event with a 500 NumberFormatException (DTSCCI-6917).
 * Fractional hours are carried into minutes so nothing the user entered is lost; fractional minutes and days are
 * rounded.</p>
 */
@Slf4j
public final class HearingDurationNormaliser {

    private static final String DAYS = "generalAppHearingDays";
    private static final String HOURS = "generalAppHearingHours";
    private static final String MINUTES = "generalAppHearingMinutes";
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);
    private static final Pattern WHOLE_NUMBER = Pattern.compile("^\\s*\\d+\\s*$");
    public static final String DURATION_NOT_WHOLE_NUMBER =
        "Enter the hearing length in whole days, hours and minutes, for example 1 hour 30 minutes";

    private HearingDurationNormaliser() {
    }

    /**
     * Normalises the applicant's hearing details and every respondent response's hearing details in place.
     */
    @SuppressWarnings("unchecked")
    public static void normalise(Map<String, Object> caseData, Object caseReference) {
        if (caseData == null) {
            return;
        }
        if (caseData.get("generalAppHearingDetails") instanceof Map<?, ?> applicantDetails) {
            normaliseDetails((Map<String, Object>) applicantDetails, caseReference);
        }
        if (caseData.get("respondentsResponses") instanceof List<?> responses) {
            for (Object response : responses) {
                if (response instanceof Map<?, ?> element
                    && element.get("value") instanceof Map<?, ?> value
                    && value.get("gaHearingDetails") instanceof Map<?, ?> details) {
                    normaliseDetails((Map<String, Object>) details, caseReference);
                }
            }
        }
    }

    /**
     * Entry validation for the hearing screen: each duration given must be a whole number.
     */
    public static List<String> validateWholeNumbers(GAHearingDetails hearingDetails) {
        List<String> errors = new ArrayList<>();
        if (hearingDetails != null
            && (notWhole(hearingDetails.getGeneralAppHearingDays())
            || notWhole(hearingDetails.getGeneralAppHearingHours())
            || notWhole(hearingDetails.getGeneralAppHearingMinutes()))) {
            errors.add(DURATION_NOT_WHOLE_NUMBER);
        }
        return errors;
    }

    private static boolean notWhole(String value) {
        return value != null && !value.isBlank() && !WHOLE_NUMBER.matcher(value).matches();
    }

    private static void normaliseDetails(Map<String, Object> details, Object caseReference) {
        BigDecimal days = parse(details, DAYS, caseReference);
        BigDecimal hours = parse(details, HOURS, caseReference);
        BigDecimal minutes = parse(details, MINUTES, caseReference);
        if (days == null && hours == null && minutes == null) {
            return;
        }
        final String before = details.get(DAYS) + "/" + details.get(HOURS) + "/" + details.get(MINUTES);

        if (hours != null && !isWhole(hours)) {
            BigDecimal wholeHours = hours.setScale(0, RoundingMode.DOWN);
            BigDecimal carried = hours.subtract(wholeHours).multiply(SIXTY);
            minutes = (minutes == null ? BigDecimal.ZERO : minutes).add(carried);
            hours = wholeHours;
        }
        if (days != null && !isWhole(days)) {
            log.warn("Rounding fractional general application hearing days {} on case {}", days, caseReference);
        }
        put(details, DAYS, days);
        put(details, HOURS, hours);
        put(details, MINUTES, minutes);

        String after = details.get(DAYS) + "/" + details.get(HOURS) + "/" + details.get(MINUTES);
        if (!before.equals(after)) {
            log.info("Normalised general application hearing duration (days/hours/minutes) on case {} from {} to {}",
                caseReference, before, after);
        }
    }

    private static BigDecimal parse(Map<String, Object> details, String field, Object caseReference) {
        Object raw = details.get(field);
        if (raw == null || raw.toString().isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(raw.toString().trim());
        } catch (NumberFormatException e) {
            log.warn("General application hearing duration {} on case {} is not a number: {}", field, caseReference, raw);
            return null;
        }
    }

    private static void put(Map<String, Object> details, String field, BigDecimal value) {
        if (value != null) {
            details.put(field, value.setScale(0, RoundingMode.HALF_UP).toPlainString());
        }
    }

    private static boolean isWhole(BigDecimal value) {
        return value.stripTrailingZeros().scale() <= 0;
    }
}
