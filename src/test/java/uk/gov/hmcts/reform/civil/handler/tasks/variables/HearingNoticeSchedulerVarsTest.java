package uk.gov.hmcts.reform.civil.handler.tasks.variables;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class HearingNoticeSchedulerVarsTest {

    @Test
    void shouldIgnoreUnknownProcessVariables() {
        ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
        Map<String, Object> variables = Map.of(
                "serviceId", "service-id",
                "dispatchedHearingIds", List.of("hearing-id-1", "hearing-id-2"),
                "totalNumberOfUnnotifiedHearings", 2,
                "incidentAutoRetriedActivityId", "activity-id"
        );

        HearingNoticeSchedulerVars result = mapper.convertValue(variables, HearingNoticeSchedulerVars.class);

        assertThat(result.getServiceId()).isEqualTo("service-id");
        assertThat(result.getDispatchedHearingIds()).containsExactly("hearing-id-1", "hearing-id-2");
        assertThat(result.getTotalNumberOfUnnotifiedHearings()).isEqualTo(2);
    }
}