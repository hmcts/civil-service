package uk.gov.hmcts.reform.civil.multiparty.config;

import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration
@Profile("!contract-test")
@EnableJpaRepositories(basePackages = "uk.gov.hmcts.reform.civil.multiparty.repository")
@EntityScan(basePackages = "uk.gov.hmcts.reform.civil.multiparty.entity")
public class MultipartyJpaConfiguration {
}
