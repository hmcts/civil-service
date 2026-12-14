package uk.gov.hmcts.reform.civil.config;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration
@Profile("!contract-test")
@EnableJpaRepositories(basePackages = {
    "uk.gov.hmcts.reform.dashboard",
    "uk.gov.hmcts.reform.draftstore",
    "uk.gov.hmcts.reform.civil.multiparty"
})
@EntityScan(basePackages = {
    "uk.gov.hmcts.reform.dashboard",
    "uk.gov.hmcts.reform.draftstore",
    "uk.gov.hmcts.reform.civil.multiparty"
})
public class DashboardJpaConfiguration {
}
