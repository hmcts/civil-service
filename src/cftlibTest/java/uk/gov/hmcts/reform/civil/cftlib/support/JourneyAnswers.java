package uk.gov.hmcts.reform.civil.cftlib.support;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The answers a user gives to each event of a journey, kept as one JSON file an event under
 * src/cftlibTest/resources/journeys.
 *
 * <p>A file holds only what the user types, not the whole case. It can use <code>${today+14}</code> for a date so
 * many days from today, and <code>${document}</code> for the URL of an uploaded document.
 */
public final class JourneyAnswers {

    private static final Pattern DAY = Pattern.compile("\\$\\{today([+-]\\d+)}");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String journey;
    private final String documentUrl;

    /**
     * The answers of a journey.
     *
     * @param journey the journey's folder under journeys
     * @param documentUrl the URL of a document the users can attach
     */
    public JourneyAnswers(String journey, String documentUrl) {
        this.journey = journey;
        this.documentUrl = documentUrl;
    }

    /**
     * The answers to an event, from the file of that name, such as CREATE_SDO.
     */
    @SneakyThrows
    public Map<String, Object> to(String file) {
        String path = "/journeys/" + journey + "/" + file + ".json";
        try (var stream = JourneyAnswers.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalArgumentException("There is no " + path);
            }
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                .replace("${document}", documentUrl);
            Matcher day = DAY.matcher(json);
            json = day.replaceAll(match -> LocalDate.now().plusDays(Long.parseLong(match.group(1))).toString());
            return MAPPER.readValue(json, new TypeReference<>() { });
        }
    }
}
