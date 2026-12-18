package uk.gov.hmcts.reform.civil.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@EnableConfigurationProperties
@ConfigurationProperties(prefix = "bulk-claim")
public class BulkClaimConfiguration {

    /**
     * Fallback PRD organisation id when SDT customer → org lookup is not yet wired.
     */
    private String defaultOrganisationId = "";

    /**
     * Fallback solicitor email when not supplied on the request / derived from IDAM.
     */
    private String defaultSolicitorEmail = "";
}
