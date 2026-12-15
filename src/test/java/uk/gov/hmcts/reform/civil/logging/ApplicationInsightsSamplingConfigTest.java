package uk.gov.hmcts.reform.civil.logging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.config.MetricsInstrumentationConfiguration;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.health.S2sSecretReadinessHealthIndicator;
import uk.gov.hmcts.reform.civil.scheduler.expiredraftstore.ExpiredDraftStoreScheduler;
import uk.gov.hmcts.reform.civil.scheduler.judgementbuffer.JudgementBufferScheduler;
import uk.gov.hmcts.reform.civil.scheduler.pollingeventemitter.PollingEventEmitterScheduler;
import uk.gov.hmcts.reform.civil.service.migration.CivilCcdDataMigrationScheduler;

import java.io.IOException;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicationInsightsSamplingConfigTest {

    private static final Path CONFIG = Path.of("lib/applicationinsights.json");

    private JsonNode overrides;

    @BeforeEach
    void setUp() throws IOException {
        overrides = new ObjectMapper().readTree(CONFIG.toFile()).at("/preview/sampling/overrides");
    }

    @Test
    void shouldKeepHealthCheckOverrideAsFirstRule() {
        JsonNode health = overrides.get(0);

        assertThat(health.get("telemetryType").asText()).isEqualTo("request");
        assertThat(health.get("percentage").asInt()).isEqualTo(1);
        JsonNode attribute = health.get("attributes").get(0);
        assertThat(attribute.get("key").asText()).isEqualTo("http.url");
        assertThat(attribute.get("matchType").asText()).isEqualTo("regexp");
        assertThat(Pattern.compile(attribute.get("value").asText()).matcher("http://localhost:4000/health/liveness")
                       .matches()).isTrue();
    }

    @Test
    void shouldKeepAllSchedulerFrameworkRequests() {
        JsonNode scheduler = schedulerOverride();

        assertThat(scheduler.get("telemetryType").asText()).isEqualTo("request");
        assertThat(scheduler.get("percentage").asInt()).isEqualTo(100);
        assertThat(scheduler.get("attributes")).hasSize(1);
        assertThat(scheduler.get("attributes").get(0).get("matchType").asText()).isEqualTo("regexp");
    }

    @Test
    void shouldMatchSchedulerFrameworkClasses() {
        Pattern pattern = schedulerPattern();

        assertThat(pattern.matcher(JudgementBufferScheduler.class.getName()).matches()).isTrue();
        assertThat(pattern.matcher(ExpiredDraftStoreScheduler.class.getName()).matches()).isTrue();
        assertThat(pattern.matcher(PollingEventEmitterScheduler.class.getName()).matches()).isTrue();
        assertThat(pattern.matcher(JudgementBufferScheduler.class.getName() + "$$SpringCGLIB$$0").matches()).isTrue();
    }

    @Test
    void shouldNotMatchScheduledMethodsOutsideSchedulerFramework() {
        Pattern pattern = schedulerPattern();

        assertThat(pattern.matcher(MetricsInstrumentationConfiguration.class.getName()).matches()).isFalse();
        assertThat(pattern.matcher(S2sSecretReadinessHealthIndicator.class.getName()).matches()).isFalse();
        assertThat(pattern.matcher(CivilCcdDataMigrationScheduler.class.getName()).matches()).isFalse();
        assertThat(pattern.matcher(BaseExternalTaskHandler.class.getName()).matches()).isFalse();
        assertThat(pattern.matcher("uk.gov.hmcts.reform.civil.schedulerx.Other").matches()).isFalse();
    }

    private JsonNode schedulerOverride() {
        return StreamSupport.stream(overrides.spliterator(), false)
            .filter(override -> "code.namespace".equals(override.at("/attributes/0/key").asText()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No code.namespace sampling override found"));
    }

    private Pattern schedulerPattern() {
        return Pattern.compile(schedulerOverride().at("/attributes/0/value").asText());
    }
}
