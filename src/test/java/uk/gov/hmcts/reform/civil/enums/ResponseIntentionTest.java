package uk.gov.hmcts.reform.civil.enums;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseIntentionTest {

    @ParameterizedTest
    @EnumSource(ResponseIntention.class)
    void shouldReturnLabel(ResponseIntention responseIntention) {
        assertThat(ResponseIntention.labelOrEmpty(responseIntention)).isEqualTo(responseIntention.getLabel());
    }

    @Test
    void shouldReturnEmptyStringForNull() {
        assertThat(ResponseIntention.labelOrEmpty(null)).isEmpty();
    }
}
