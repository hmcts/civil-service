package uk.gov.hmcts.reform.civil.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * CaseDetailsConverter used to set this on the shared mapper after startup. Jackson 3 mappers are
 * immutable, so the application mapper is built with the same inclusion.
 */
@Configuration
public class NonEmptyJacksonInclusionConfiguration {

    @Bean
    public JsonMapperBuilderCustomizer nonEmptyInclusionCustomizer() {
        return builder -> builder.changeDefaultPropertyInclusion(inclusion -> inclusion
            .withValueInclusion(JsonInclude.Include.NON_EMPTY)
            .withContentInclusion(JsonInclude.Include.NON_EMPTY));
    }
}
