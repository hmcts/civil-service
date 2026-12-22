package uk.gov.hmcts.reform.civil.config;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.camunda.bpm.client.ExternalTaskClient;
import org.camunda.bpm.client.backoff.BackoffStrategy;
import org.camunda.bpm.client.interceptor.ClientRequestContext;
import org.camunda.bpm.client.interceptor.ClientRequestInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.beans.factory.annotation.Qualifier;
import uk.gov.hmcts.reform.authorisation.filters.ServiceAuthFilter;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.handler.tasks.GuardedTopicRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

@Configuration
@EnableRetry
public class ExternalTaskListenerConfiguration {

    private final String baseUrl;
    private final AuthTokenGenerator authTokenGenerator;
    private final EventProperties eventProperties;

    @Autowired
    public ExternalTaskListenerConfiguration(@Value("${feign.client.config.processInstance.url}") String baseUrl,
                                             AuthTokenGenerator authTokenGenerator,
                                             EventProperties eventProperties) {
        this.baseUrl = baseUrl;
        this.authTokenGenerator = authTokenGenerator;
        this.eventProperties = eventProperties;
    }

    /**
     * Backoff applied by the external task client between {@code fetchAndLock} attempts.
     *
     * <p>Without a real backoff a transient upstream outage - the gateway returning
     * 502/503/504 error pages that the client cannot parse into an {@code EngineRestExceptionDto} -
     * becomes a tight, zero-delay retry loop that hammers Camunda and floods the logs with
     * {@code EngineClientException} (EXC-CS-020).
     *
     * <p>{@link CamundaErrorAwareBackoffStrategy} only backs off when a {@code fetchAndLock} call
     * actually errors; a successful or empty poll stays at {@code 0ms} (the 20s long-poll already
     * paces the loop). Because the backoff never touches healthy pickup latency the cap can be set
     * high enough - {@code EVENT_CLIENT_BACKOFF_MAX}, default 60s - to genuinely throttle a retry
     * storm. Pairs with {@link NonJsonCamundaErrorResponseInterceptor}, which turns the otherwise
     * status-less parse failure into a typed 5xx error this strategy can see.
     */
    @Bean
    public BackoffStrategy externalTaskBackoffStrategy() {
        return newBackoffStrategy();
    }

    /**
     * A fresh strategy per client. {@link CamundaErrorAwareBackoffStrategy} holds the consecutive
     * error count in an {@code AtomicInteger}, so sharing one instance between the two clients
     * would let the scheduler client's errors back off the case driven client and vice versa,
     * which is the cross contamination the split exists to prevent. Each client therefore gets its
     * own counter rather than the singleton bean above.
     */
    BackoffStrategy newBackoffStrategy() {
        return new CamundaErrorAwareBackoffStrategy(
            eventProperties.getClientBackoffInitial(),
            eventProperties.getClientBackoffFactor(),
            eventProperties.getClientBackoffMax());
    }

    /**
     * Topics whose handlers are batch dispatchers. They either sleep on the subscription thread
     * via {@code BaseExternalTaskHandler.throttle()} once a batch exceeds 25, or they process very
     * large batches. Isolating them stops a paced batch stalling pickup for case driven work.
     *
     * <p>Measured in production over 7 days: AUTOMATED_HEARING_NOTICE sleeps roughly 347 minutes a
     * week, BUNDLE_CREATION_CHECK 185 and HEARING_CVP_LINK 178. HEARING_FEE_CHECK does not sleep
     * but runs a batch capped at 10,000 for about 13 minutes daily.
     *
     * <p>The GA batch processors (CoscApplicationProcessor and the GA* scheduler topics) search for
     * every case due and process them in one task. On perftest CoscApplicationProcessor held a
     * case driven worker for 73 seconds at 16:00 while no case task started on that pod.
     *
     * <p>Anything absent from this set routes to the case driven client, which is what every topic
     * gets today, so adding a subscription cannot silently change how an existing one is served.
     */
    private static final Set<String> SCHEDULER_TOPICS = Set.of(
        "AUTOMATED_HEARING_NOTICE",
        "BUNDLE_CREATION_CHECK",
        "CLAIM_DETAILS_NOTIFICATION_DEADLINE",
        "CLAIM_DISMISSED_DEADLINE",
        "CoscApplicationProcessor",
        "DEFENDANT_RESPONSE_DEADLINE_CHECK",
        "EVIDENCE_UPLOAD_CHECK",
        "FULL_ADMIT_PAY_IMMEDIATELY_NO_PAYMENT_CHECK",
        "GADocUploadNotifyScheduler",
        "GAJudgeRevisitProcessor",
        "GAOrderMadeScheduler",
        "GARespondentResponseCheckScheduler",
        "GAResponseDeadlineProcessor",
        "GAUnlessOrderScheduler",
        "GenerateCsvAndSendToMmt",
        "GenerateJsonAndSendToMmt",
        "HEARING_CVP_LINK",
        "HEARING_FEE_CHECK",
        "HEARING_READINESS_CHECK",
        "INCIDENT_RETRY_EVENT",
        "MANAGE_STAY_WA_TASK_SCHEDULER",
        "MIGRATE_CASES_EVENTS",
        "MOVE_TO_DECISION_OUTCOME",
        "ORDER_REVIEW_OBLIGATION_CHECK",
        "POLLING_EVENT_EMITTER",
        "REQUEST_FOR_RECONSIDERATION_NOTIFICATION_CHECK",
        "RETRIGGER_CASES_EVENTS",
        "RETRIGGER_GA_UPDATE_CMLOCATION_EVENTS",
        "RETRIGGER_UPDATE_LOCATION_EVENTS",
        "SETTLEMENT_NO_RESPONSE_FROM_DEFENDANT_CHECK",
        "TAKE_CASE_OFFLINE",
        "TRIAL_READY_CHECK",
        "TRIAL_READY_NOTIFICATION_CHECK",
        "TRIGGER_SCHEDULER"
    );

    /**
     * The client every listener injects. Routes each subscription to the real clients below, so
     * none of the 39 listeners needs to know there is more than one, or how many.
     */
    // Spring infers close() or shutdown() as destroy methods, never stop(). Without this, every
    // client keeps its subscription thread running after the context closes. In unit tests that
    // thread has no subscriptions, so it spins on a full core for the life of the test JVM.
    // ExternalTaskClientLifecycle stops them first on a normal shutdown; this covers a context that
    // fails before its lifecycle beans start.
    @Bean(destroyMethod = "stop")
    @Primary
    public ExternalTaskClient client(
        CaseDrivenExternalTaskClients caseDrivenClients,
        @Qualifier("schedulerExternalTaskClient") ExternalTaskClient schedulerClient) {
        return new TopicRoutingExternalTaskClient(
            caseDrivenClients.clients(), schedulerClient, SCHEDULER_TOPICS);
    }

    @Bean
    public ExternalTaskClientLifecycle externalTaskClientLifecycle(ExternalTaskClient client) {
        return new ExternalTaskClientLifecycle(client);
    }

    /**
     * One client, so one subscription thread, per configured case driven slot.
     *
     * <p>Measured justification, from functional test runs on the PR 8438 preview. One client
     * reached 95% occupancy in its densest minute while raising {@code maxTasks} to 10 left peak
     * queue depth unchanged, so the constraint is thread count rather than batch size. Adding
     * clients demonstrably adds working threads: handler work exceeded one thread's worth of wall
     * clock once there were two, and observed concurrency matched the configured count every time.
     *
     * <p>The preview could not rank the counts, so do not read the default as an optimum. Task
     * duration there tracks elapsed time rather than worker count, and the slowest of four runs
     * was a two client one. See {@link uk.gov.hmcts.reform.civil.config.properties.EventProperties}
     * for the figures and why a production trial is what settles it.
     *
     * <p>Wrapped in {@link CaseDrivenExternalTaskClients} rather than returned as a
     * {@code List<ExternalTaskClient>} bean so Spring's collection injection cannot supply the
     * router and the scheduler client in its place.
     */
    @Bean
    public CaseDrivenExternalTaskClients caseDrivenExternalTaskClients(GuardedTopicRegistry guardedTopicRegistry) {
        int count = eventProperties.getCaseDrivenClients();
        if (count < 1) {
            throw new IllegalStateException(
                "async.event.caseDrivenClients must be at least 1 but was " + count);
        }
        List<ExternalTaskClient> clients = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            clients.add(buildClient(newBackoffStrategy(), guardedTopicRegistry, eventProperties.getCaseDrivenMaxTasks()));
        }
        return new CaseDrivenExternalTaskClients(clients);
    }

    @Bean("schedulerExternalTaskClient")
    public ExternalTaskClient schedulerExternalTaskClient(GuardedTopicRegistry guardedTopicRegistry) {
        return buildClient(newBackoffStrategy(), guardedTopicRegistry, eventProperties.getSchedulerMaxTasks());
    }

    /**
     * HttpClient 5 pool tuning for Camunda {@code fetchAndLock} (EXC-CS-037).
     *
     * <p>Default {@code validateAfterInactivity} is unset, so stale keep-alive sockets
     * are reused after Camunda pod restarts or idle timeouts and surface as
     * {@code NoHttpResponseException}. Any response timeout set here must be well
     * above the long-poll {@code asyncResponseTimeout} (20000ms), or it would race it (EXC-CS-105).
     */
    private ExternalTaskClient buildClient(BackoffStrategy externalTaskBackoffStrategy,
                                           GuardedTopicRegistry guardedTopicRegistry,
                                           int maxTasks) {
        ExternalTaskClient client = ExternalTaskClient.create()
            .addInterceptor(new ServiceAuthProvider())
            .asyncResponseTimeout(eventProperties.getResponseTimeout())
            .maxTasks(maxTasks)
            .backoffStrategy(externalTaskBackoffStrategy)
            .lockDuration(eventProperties.getLockDuration()) //wait for some time to finish task before it gets picked by another client
            .baseUrl(baseUrl)
            .customizeHttpClient(httpClientBuilder -> httpClientBuilder
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                    .setDefaultConnectionConfig(ConnectionConfig.custom()
                        .setValidateAfterInactivity(TimeValue.ofMilliseconds(
                            eventProperties.getHttpValidateAfterInactivityMs()))
                        .setConnectTimeout(Timeout.ofMilliseconds(5000))
                        .build())
                    .build())
                .evictExpiredConnections()
                .evictIdleConnections(TimeValue.ofSeconds(10))
                .addResponseInterceptorLast(new NonJsonCamundaErrorResponseInterceptor())
                .setRetryStrategy(new CamundaStaleConnectionRetryStrategy()))
            .build();
        // records each topic and its handler so the hourly incident retry can find the guarded topics
        return TopicRecordingExternalTaskClient.wrap(client, guardedTopicRegistry);
    }

    public class ServiceAuthProvider implements ClientRequestInterceptor {

        @Override
        public void intercept(ClientRequestContext requestContext) {
            requestContext.addHeader(ServiceAuthFilter.AUTHORISATION, authTokenGenerator.generate());
        }
    }
}
