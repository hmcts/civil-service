package uk.gov.hmcts.reform.civil.service.search.judgementbuffer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.model.search.PageToken;
import uk.gov.hmcts.reform.civil.model.search.PaginatedQuery;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.service.search.calculator.SearchDateTimeCalculator;
import uk.gov.hmcts.reform.civil.service.search.common.CommonQueryConstructs;
import uk.gov.hmcts.reform.civil.testutils.ObjectMapperFactory;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JudgementBufferExpiredQueryProviderTest {

    // Monday 6 July 2026 is in British Summer Time
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 6, 10, 0);
    private static final LocalDate RUN_DATE = LocalDate.of(2026, 7, 6);
    // 3rd most recent working day on or before Mon 6 Jul is Thu 2 Jul, so requests up to Wed 1 Jul are released
    private static final LocalDate CUTOFF_DATE = LocalDate.of(2026, 7, 1);
    private static final String EXCLUSIVE_UPPER_BOUND = "2026-07-02T00:00:00";
    private static final int JUDGEMENT_BUFFER_WORKING_DAYS = 3;
    private static final String RANGE_POINTER = "/query/bool/should/0/bool/must/0/range/data.joDJCreatedDate";

    private final ObjectMapper objectMapper = ObjectMapperFactory.instance();

    @Spy
    private CommonQueryConstructs commonQueryConstructs;

    @Mock
    private SearchDateTimeCalculator dateTimeCalculator;

    @Mock
    private Time time;

    @InjectMocks
    private JudgementBufferExpiredQueryProvider provider;

    @BeforeEach
    void setUp() {
        when(time.now()).thenReturn(NOW);
        when(dateTimeCalculator.latestRequestDateReleasableOn(RUN_DATE, JUDGEMENT_BUFFER_WORKING_DAYS)).thenReturn(CUTOFF_DATE);
    }

    @Test
    void shouldReturnCorrectInitialPaginatedQuery() throws Exception {
        // Given
        PageToken pageToken = PageToken.initial();
        int pageSize = 50;

        // When
        PaginatedQuery query = provider.getPaginatedQuery(pageToken, pageSize);

        // Then
        JsonNode json = objectMapper.readTree(query.getJsonString(objectMapper));

        assertThat(json.get("size").asInt()).isEqualTo(50);
        assertThat(json.get("from").asInt()).isEqualTo(0);
        assertThat(json.get("track_total_hits").asBoolean()).isTrue();
        assertThat(json.has("search_after")).isFalse();

        assertThat(json.get("_source").get(0).asText()).isEqualTo("reference");
        assertThat(json.get("sort").get(0).get("reference.keyword").asText()).isEqualTo("asc");

        assertThat(json.toString()).contains("data.joDJCreatedDate");
        assertThat(json.toString()).contains("JUDGMENT_REQUESTED");

        verify(dateTimeCalculator).latestRequestDateReleasableOn(RUN_DATE, JUDGEMENT_BUFFER_WORKING_DAYS);
    }

    @Test
    void shouldSelectCasesBeforeMidnightAfterCutoffDay() throws Exception {
        // When
        PaginatedQuery query = provider.getPaginatedQuery(PageToken.initial(), 50);

        // Then
        JsonNode json = objectMapper.readTree(query.getJsonString(objectMapper));
        JsonNode range = json.at(RANGE_POINTER);

        assertThat(range.isMissingNode()).isFalse();
        assertThat(range.has("lte")).isFalse();
        assertThat(range.toString()).contains(EXCLUSIVE_UPPER_BOUND);
        assertThat(range.get("lt").asText()).isEqualTo(EXCLUSIVE_UPPER_BOUND);
        assertThat(json.toString()).doesNotContain("02:00:00");
    }

    @Test
    void shouldReturnCorrectQueryWithSearchAfter() throws Exception {
        // Given
        PageToken pageToken = PageToken.of("12345");
        int pageSize = 10;

        // When
        PaginatedQuery query = provider.getPaginatedQuery(pageToken, pageSize);

        // Then
        JsonNode json = objectMapper.readTree(query.getJsonString(objectMapper));

        assertThat(json.get("size").asInt()).isEqualTo(10);
        assertThat(json.get("from").asInt()).isEqualTo(0);
        assertThat(json.get("search_after").get(0).asText()).isEqualTo("12345");
        assertThat(json.get("sort").get(0).get("reference.keyword").asText()).isEqualTo("asc");

        verify(dateTimeCalculator).latestRequestDateReleasableOn(RUN_DATE, JUDGEMENT_BUFFER_WORKING_DAYS);
    }
}
