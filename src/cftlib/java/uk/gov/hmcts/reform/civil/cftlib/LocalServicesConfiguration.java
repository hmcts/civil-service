package uk.gov.hmcts.reform.civil.cftlib;

import com.launchdarkly.sdk.server.Components;
import com.launchdarkly.sdk.server.LDClient;
import com.launchdarkly.sdk.server.LDConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;
import uk.gov.hmcts.reform.civil.notify.NotificationsConfiguration;
import uk.gov.service.notify.NotificationClient;

/**
 * Points this service's outbound calls at local stand-ins under cftlib, where configuration alone cannot.
 */
@Configuration
public class LocalServicesConfiguration {

    /**
     * GOV.UK Notify, replaced by wiremock. {@link NotificationsConfiguration} always uses Notify's own API.
     */
    @Bean
    @Primary
    public NotificationClient localNotificationClient(NotificationsProperties properties,
                                                      @Value("${GOV_NOTIFY_BASE_URL}") String baseUrl) {
        return new NotificationClient(properties.getGovNotifyApiKey(), baseUrl);
    }

    /**
     * LaunchDarkly, replaced by the flags in {@link FeatureFlags}, which tests can change.
     */
    @Bean
    @Primary
    public LDClient localLdClient(FeatureFlags flags) {
        return new LDClient("cftlib", new LDConfig.Builder()
            .dataSource(flags.dataSource())
            .events(Components.noEvents())
            .build());
    }
}
