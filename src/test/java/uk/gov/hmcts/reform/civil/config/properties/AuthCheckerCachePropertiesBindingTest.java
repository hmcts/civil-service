package uk.gov.hmcts.reform.civil.config.properties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import uk.gov.hmcts.reform.auth.checker.spring.AuthCheckerProperties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the auth-checker user cache settings in application.yaml to the library's property names.
 *
 * <p>A misspelt key is silent: the library falls back to its 60s default and every request keeps
 * calling IDAM /details. Loading the real application.yaml is the only way to catch that.
 */
class AuthCheckerCachePropertiesBindingTest {

    @Test
    void applicationYamlShouldRaiseTheUserCacheTtlAboveTheLibraryDefault() {
        new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfig.class)
            .run(it -> {
                AuthCheckerProperties.CacheProperties user = it.getBean(AuthCheckerProperties.class).getUser();

                assertThat(user.getTtlInSeconds()).isEqualTo(300);
                assertThat(user.getMaximumSize()).isEqualTo(5000);
            });
    }

    @Test
    void shouldLetTheEnvironmentOverrideTheUserCacheTtl() {
        new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfig.class)
            .withPropertyValues("AUTH_CHECKER_USER_CACHE_TTL_SECONDS=120")
            .run(it -> assertThat(it.getBean(AuthCheckerProperties.class).getUser().getTtlInSeconds())
                .isEqualTo(120));
    }

    @Test
    void shouldLeaveTheServiceCacheAtTheLibraryDefault() {
        new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(TestConfig.class)
            .run(it -> assertThat(it.getBean(AuthCheckerProperties.class).getService().getTtlInSeconds())
                .isEqualTo(60));
    }

    @EnableConfigurationProperties(AuthCheckerProperties.class)
    static class TestConfig {
    }
}
