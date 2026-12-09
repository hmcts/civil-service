package uk.gov.hmcts.reform.civil.notify.audit;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class NotificationAuditConfigurationTest {

    private final ApplicationContextRunner context =
        new ApplicationContextRunner()
            .withUserConfiguration(
                DatabaseNotificationAuditService.class
            )
            .withBean(JdbcTemplate.class,
                () -> mock(JdbcTemplate.class));

    @Test
    void shouldEnableDatabaseAuditWhenTestingSupportEnabled() {
        context.withPropertyValues("testing.support.enabled=true")
            .run(applicationContext -> {
                assertThat(applicationContext)
                    .hasSingleBean(NotificationAuditService.class);

                assertThat(applicationContext)
                    .hasSingleBean(DatabaseNotificationAuditService.class);
            });
    }

    @Test
    void shouldDisableAuditWhenTestingSupportDisabled() {
        context.withPropertyValues("testing.support.enabled=false")
            .run(applicationContext ->
                assertThat(applicationContext)
                    .doesNotHaveBean(NotificationAuditService.class));
    }

    @Test
    void shouldDisableAuditByDefault() {
        context.run(applicationContext ->
            assertThat(applicationContext)
                .doesNotHaveBean(NotificationAuditService.class));
    }
}
