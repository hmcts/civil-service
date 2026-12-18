package uk.gov.hmcts.reform.civil.service.search.judgementbuffer;

import lombok.extern.slf4j.Slf4j;
import org.elasticsearch.index.query.BoolQueryBuilder;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.search.PageToken;
import uk.gov.hmcts.reform.civil.model.search.PaginatedQuery;
import uk.gov.hmcts.reform.civil.service.Time;
import uk.gov.hmcts.reform.civil.service.search.calculator.SearchDateTimeCalculator;
import uk.gov.hmcts.reform.civil.service.search.common.CommonQueryConstructs;
import uk.gov.hmcts.reform.civil.service.search.common.PaginatedQueryProvider;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.elasticsearch.index.query.QueryBuilders.boolQuery;
import static org.elasticsearch.index.query.QueryBuilders.rangeQuery;
import static uk.gov.hmcts.reform.civil.helpers.LocalDateTimeHelper.LOCAL_ZONE;

/**
 * Provides the ElasticSearch query for identifying expired judgements.
 * This identifies cases in 'JUDGMENT_REQUESTED' state whose judgment was requested on or before the latest
 * request date that the run on the current UK date may release.
 *
 * <p>A judgment requested on calendar day R (at any time of day) is entered by the run on the 3rd working day
 * after R, excluding weekends and England and Wales bank holidays. Cases are therefore compared by calendar day:
 * {@code joDJCreatedDate} must be strictly before 00:00 on the day after the cut-off day.</p>
 */
@Component
@Slf4j
public class JudgementBufferExpiredQueryProvider implements PaginatedQueryProvider {

    private static final int JUDGEMENT_BUFFER_WORKING_DAYS = 3;
    private static final int START_INDEX = 0;
    private final CommonQueryConstructs commonQueryConstructs;
    private final SearchDateTimeCalculator dateTimeCalculator;
    private final Time time;

    public JudgementBufferExpiredQueryProvider(CommonQueryConstructs commonQueryConstructs,
                                               SearchDateTimeCalculator dateTimeCalculator,
                                               Time time) {
        this.commonQueryConstructs = commonQueryConstructs;
        this.dateTimeCalculator = dateTimeCalculator;
        this.time = time;
    }

    /**
     * Builds the paginated query for expired judgements.
     *
     * @param pageToken the token containing the 'search_after' value
     * @param pageSize the number of results to return
     * @return a PaginatedQuery containing the ES query
     */
    @Override
    public PaginatedQuery getPaginatedQuery(PageToken pageToken, int pageSize) {
        LocalDate runDate = time.now().atZone(LOCAL_ZONE).toLocalDate();
        LocalDate cutoffDate = dateTimeCalculator.latestRequestDateReleasableOn(runDate, JUDGEMENT_BUFFER_WORKING_DAYS);
        LocalDateTime exclusiveUpperBound = cutoffDate.plusDays(1).atStartOfDay();
        log.info("Call to JudgementBufferExpiredQueryProvider query with runDate {}, cutoffDate {}, "
                     + "joDJCreatedDate before {}", runDate, cutoffDate, exclusiveUpperBound);

        return new PaginatedQuery(
            buildExpiredJudgmentsQuery(exclusiveUpperBound),
            List.of("reference"),
            START_INDEX,
            pageToken,
            pageSize
        );
    }

    private BoolQueryBuilder buildExpiredJudgmentsQuery(LocalDateTime exclusiveUpperBound) {
        return boolQuery()
            .minimumShouldMatch(1)
            .should(boolQuery()
                        .must(rangeQuery("data.joDJCreatedDate").lt(formatToIsoLocal(exclusiveUpperBound)))
                        .must(commonQueryConstructs.beState(CaseState.JUDGMENT_REQUESTED))
            );
    }

    private String formatToIsoLocal(LocalDateTime dateTime) {
        return dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}
