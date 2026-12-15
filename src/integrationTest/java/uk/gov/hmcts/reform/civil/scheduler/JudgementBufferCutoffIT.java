package uk.gov.hmcts.reform.civil.scheduler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uk.gov.hmcts.reform.ccd.client.model.SearchResult;
import uk.gov.hmcts.reform.civil.Application;
import uk.gov.hmcts.reform.civil.bankholidays.BankHolidays;
import uk.gov.hmcts.reform.civil.bankholidays.BankHolidaysApi;
import uk.gov.hmcts.reform.civil.config.TestIdamConfiguration;
import uk.gov.hmcts.reform.civil.scheduler.judgementbuffer.JudgementBufferScheduler;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.TelemetryService;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.test.config.CoreCaseDataApiMockHelperConfiguration;
import uk.gov.hmcts.test.helper.CoreCaseDataApiMockHelper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * Runs the real scheduler, search service, query provider, calculator and working day logic in the Spring
 * context and checks the Elasticsearch query that is actually sent to CCD. Only the clock, the bank holidays
 * API and the CCD client are faked.
 */
@ActiveProfiles("integration-test")
@SpringBootTest(classes = {Application.class, TestIdamConfiguration.class, CoreCaseDataApiMockHelperConfiguration.class}, properties = {
    "test.id=JudgementBufferCutoffIT",
    "search.judgement-buffer.pageSize=50",
    "scheduler.lockAtLeastFor=PT0S"
})
public class JudgementBufferCutoffIT {

    private static final String RANGE_POINTER = "/query/bool/should/0/bool/must/0/range/data.joDJCreatedDate";
    private static final String STATE_POINTER = "/query/bool/should/0/bool/must/1/bool/must/0/match/state/query";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private JudgementBufferScheduler scheduler;

    @Autowired
    private CoreCaseDataApiMockHelper coreCaseDataApiMockHelper;

    @MockitoBean
    private Time time;

    @MockitoBean
    private BankHolidaysApi bankHolidaysApi;

    @MockitoBean
    private TelemetryService telemetryService;

    @MockitoBean
    private FeatureToggleService featureToggleService;

    @BeforeEach
    void setUp() {
        reset(telemetryService, featureToggleService, bankHolidaysApi);
        coreCaseDataApiMockHelper.resetMocks();
        coreCaseDataApiMockHelper.setupIdamClient();
        when(featureToggleService.isJudgmentBufferEnabled()).thenReturn(true);
        when(featureToggleService.isSpringSchedulerEnabled(JudgementBufferScheduler.SCHEDULER_NAME)).thenReturn(true);
        when(bankHolidaysApi.retrieveAll()).thenReturn(englandAndWalesBankHolidays(
            LocalDate.of(2026, 12, 25),
            LocalDate.of(2026, 12, 28),
            LocalDate.of(2027, 1, 1)
        ));
        coreCaseDataApiMockHelper.mockElasticSearchResult(SearchResult.builder().total(0).cases(List.of()).build());
    }

    @ParameterizedTest(name = "run at {0} sends joDJCreatedDate upper bound {1}")
    @CsvSource({
        // Tue 1 Dec 2026, the run that released 170 judgments a day early: only requests up to Thu 26 Nov
        "2026-12-01T02:00:00, 2026-11-27T00:00:00",
        // Wed 2 Dec: Friday, Saturday and Sunday requests are now released
        "2026-12-02T02:00:00, 2026-11-30T00:00:00",
        // Tue 8 Dec: the next affected run releases Thursday 3 Dec requests and earlier only
        "2026-12-08T02:00:00, 2026-12-04T00:00:00",
        // Christmas and New Year 2026 bank holidays
        "2026-12-29T02:00:00, 2026-12-23T00:00:00",
        "2026-12-31T02:00:00, 2026-12-29T00:00:00",
        "2027-01-06T02:00:00, 2027-01-04T00:00:00",
        // Summer time: the cron may fire at 02:00 UTC, which is 03:00 UK time, on the same UK date
        "2026-07-06T03:00:00, 2026-07-02T00:00:00"
    })
    void shouldSendUpperBoundForUkRunDateToCcd(LocalDateTime runTime, String expectedUpperBound) throws Exception {
        when(time.now()).thenReturn(runTime);

        scheduler.runScheduledTask();

        List<String> queries = coreCaseDataApiMockHelper.getElasticSearchQueries();
        assertThat(queries).hasSize(1);
        JsonNode query = objectMapper.readTree(queries.get(0));
        JsonNode range = query.at(RANGE_POINTER);
        assertThat(range.isMissingNode()).isFalse();
        assertThat(range.has("lte")).isFalse();
        assertThat(range.get("lt").asText()).isEqualTo(expectedUpperBound);
        assertThat(query.at(STATE_POINTER).asText()).isEqualTo("JUDGMENT_REQUESTED");
    }

    private static BankHolidays englandAndWalesBankHolidays(LocalDate... dates) {
        BankHolidays bankHolidays = new BankHolidays();
        bankHolidays.englandAndWales = new BankHolidays.Division();
        bankHolidays.englandAndWales.events = Stream.of(dates)
            .map(date -> {
                BankHolidays.Division.EventDate event = new BankHolidays.Division.EventDate();
                event.date = date;
                return event;
            })
            .toList();
        return bankHolidays;
    }
}
