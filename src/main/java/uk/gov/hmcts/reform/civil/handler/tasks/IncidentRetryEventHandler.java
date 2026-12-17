package uk.gov.hmcts.reform.civil.handler.tasks;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.client.task.ExternalTask;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.callback.CallbackFailureClassifier;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.model.camunda.CamundaIncident;
import uk.gov.hmcts.reform.civil.model.camunda.CamundaProcessInstance;
import uk.gov.hmcts.reform.civil.model.camunda.CamundaVariableValue;
import uk.gov.hmcts.reform.civil.service.CaseTaskTrackingService;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.camunda.CamundaRuntimeApi;
import uk.gov.hmcts.reform.civil.service.search.CasesStuckCheckSearchService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Slf4j
@Component
public class IncidentRetryEventHandler extends BaseExternalTaskHandler {

    private record StuckCaseSummaryItem(String caseId, String incidentId, String processInstanceId, String failedActivityId) {
    }

    private static final class IncidentRetryContext {
        private final String serviceAuthorization;
        private final boolean clearRetryMarker;
        private final AtomicInteger totalRetries = new AtomicInteger();
        private final AtomicInteger successRetries = new AtomicInteger();
        private final AtomicInteger failedRetries = new AtomicInteger();
        private final Set<String> caseIds = ConcurrentHashMap.newKeySet();
        private final Set<String> trackedStuckCaseIds = ConcurrentHashMap.newKeySet();
        private final List<StuckCaseSummaryItem> stuckCasesForManualIntervention =
            Collections.synchronizedList(new ArrayList<>());

        private IncidentRetryContext(String serviceAuthorization, boolean clearRetryMarker) {
            this.serviceAuthorization = serviceAuthorization;
            this.clearRetryMarker = clearRetryMarker;
        }
    }

    private record StuckCaseSearchEnrichment(
        String processInstanceId,
        String incidentId,
        String incidentMessage,
        String stateId,
        String lastEventId,
        String failedActivityId,
        String retryStatus
    ) {
    }

    private final CasesStuckCheckSearchService casesStuckCheckSearchService;
    private final CamundaRuntimeApi camundaRuntimeApi;
    private final AuthTokenGenerator authTokenGenerator;
    private final CaseTaskTrackingService caseTaskTrackingService;
    private final CoreCaseDataService coreCaseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final GuardedTopicRegistry guardedTopicRegistry;

    public IncidentRetryEventHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        CasesStuckCheckSearchService casesStuckCheckSearchService,
        CamundaRuntimeApi camundaRuntimeApi,
        AuthTokenGenerator authTokenGenerator,
        CaseTaskTrackingService caseTaskTrackingService,
        CoreCaseDataService coreCaseDataService,
        CaseDetailsConverter caseDetailsConverter,
        GuardedTopicRegistry guardedTopicRegistry
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.casesStuckCheckSearchService = casesStuckCheckSearchService;
        this.camundaRuntimeApi = camundaRuntimeApi;
        this.authTokenGenerator = authTokenGenerator;
        this.caseTaskTrackingService = caseTaskTrackingService;
        this.coreCaseDataService = coreCaseDataService;
        this.caseDetailsConverter = caseDetailsConverter;
        this.guardedTopicRegistry = guardedTopicRegistry;
    }

    private static final int MAX_THREADS = 10;
    private static final String RETRY_MODE_VARIABLE = "retryMode";
    private static final String GUARDED_ONLY_MODE = "GUARDED_ONLY";
    private static final String LOOKBACK_MINUTES_VARIABLE = "incidentLookbackMinutes";
    private static final long DEFAULT_LOOKBACK_MINUTES = 70L;
    private static final long MAX_LOOKBACK_MINUTES = 24L * 60L;
    private static final String FAILED_EXTERNAL_TASK_INCIDENT = "failedExternalTask";
    private static final String TENANT_ID = "civil";
    private static final String TOPIC_NAME = "topicName";
    /**
     * Process variable set on a process instance when the short-interval run retries it, holding the
     * id of the activity that was retried. The short-interval run skips a later incident at the same
     * activity, so a task that keeps failing is retried once and then left to the daily run, which
     * retries everything and clears the marker. An incident at a different activity is retried and
     * overwrites the marker.
     */
    static final String RETRIED_MARKER_VARIABLE = "incidentAutoRetriedActivityId";
    private static final String CASE_ID_VARIABLE = "caseId";
    private static final String STATE_ID_VARIABLE = "stateId";
    private static final String EVENT_ID_VARIABLE = "eventId";
    private static final int PAGE_SIZE = 50;
    private static final Pattern ALREADY_PROCESSED_PATTERN =
        Pattern.compile("already processed|already performed", Pattern.CASE_INSENSITIVE);
    private static final String ACTIVITY_ID = "activityId";
    private static final String FAILED_EXTERNAL_TASK_INCIDENT_TYPE = "failedExternalTask";
    private static final String INCIDENT_TIMESTAMP = "incidentTimestamp";
    private static final String SEARCH_RESULT_INCIDENT_MESSAGE =
        "Detected by CasesStuckCheckSearchService after incident retry processing";
    private static final String UNKNOWN = "UNKNOWN";
    private static final String STUCK_CASE_EVENT_TYPE = "incidentRetry";
    private static final String STUCK_CASE_EVENT_NAME = "StuckCaseDetected";
    private static final String STUCK_CASE_DAILY_EVENT_TYPE = "incidentRetryDailySummary";
    private static final String STUCK_CASE_DAILY_EVENT_NAME = "StuckCasesDailyDigest";
    private static final String MULTIPLE_CASES = "MULTIPLE";
    private static final DateTimeFormatter INCIDENT_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSZ")
            .withZone(ZoneOffset.UTC);

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        // read from the full variable map so the daily run keeps reading exactly the variables it always did
        Map<String, Object> allVariables = externalTask.getAllVariables();
        if (isGuardedOnlyMode(allVariables)) {
            return handleGuardedOnlyRetry(resolveLookbackMinutes(allVariables));
        }

        String incidentStartTime = resolveStartTime(externalTask.getVariable("incidentStartTime"));
        String incidentEndTime = resolveEndTime(externalTask.getVariable("incidentEndTime"));
        String incidentMessageLike = externalTask.getVariable("incidentMessageLike");

        log.info("Incident retry process using date range {} → {}", incidentStartTime, incidentEndTime);

        IncidentRetryContext retryContext = new IncidentRetryContext(authTokenGenerator.generate(), true);

        processAllIncidents(
            retryContext,
            incidentStartTime,
            incidentEndTime,
            incidentMessageLike
        );

        log.info(
            "Incident retry completed. Total={}, Success={}, Failed={}",
            retryContext.totalRetries.get(),
            retryContext.successRetries.get(),
            retryContext.failedRetries.get()
        );

        log.info(
            "All caseIds retried between incidents startTime={} and endTime={}: {}",
            incidentStartTime,
            incidentEndTime,
            retryContext.caseIds
        );

        log.info("Call cases stuck check search service to log cases being stuck in app insights");

        String stuckCasesFromPastDays = externalTask.getVariable("stuckCasesFromPastDays");
        Set<CaseDetails> stuckCases = casesStuckCheckSearchService.getCases(stuckCasesFromPastDays != null ? stuckCasesFromPastDays : "7");
        trackStuckCasesFromSearchResults(stuckCases, retryContext);

        trackDailyStuckCasesSummary(
            incidentStartTime,
            incidentEndTime,
            stuckCases,
            retryContext
        );

        return new ExternalTaskData();
    }

    private boolean isGuardedOnlyMode(Map<String, Object> variables) {
        return variables != null
            && GUARDED_ONLY_MODE.equalsIgnoreCase(String.valueOf(variables.get(RETRY_MODE_VARIABLE)));
    }

    private long resolveLookbackMinutes(Map<String, Object> variables) {
        Object configured = variables.get(LOOKBACK_MINUTES_VARIABLE);
        if (configured != null) {
            try {
                long minutes = Long.parseLong(String.valueOf(configured).trim());
                if (minutes > MAX_LOOKBACK_MINUTES) {
                    log.warn("{} value {} exceeds the maximum, using {}",
                             LOOKBACK_MINUTES_VARIABLE, minutes, MAX_LOOKBACK_MINUTES);
                    return MAX_LOOKBACK_MINUTES;
                }
                if (minutes > 0) {
                    return minutes;
                }
            } catch (NumberFormatException e) {
                log.warn("Ignoring invalid {} value '{}'", LOOKBACK_MINUTES_VARIABLE, configured);
            }
        }
        return DEFAULT_LOOKBACK_MINUTES;
    }

    /**
     * Short-interval run: retries each open incident raised in the last {@code lookbackMinutes}, but
     * only when the failed task belongs to a retry guarded topic and this run has not already retried
     * the same activity on its process instance (see {@link #RETRIED_MARKER_VARIABLE}). It sends no
     * stuck-case events or digest and runs no CCD search; the daily run does all of these.
     */
    private ExternalTaskData handleGuardedOnlyRetry(long lookbackMinutes) {
        Instant now = Instant.now();
        String raisedAfter = INCIDENT_FORMATTER.format(now.minus(lookbackMinutes, ChronoUnit.MINUTES));
        String raisedBefore = INCIDENT_FORMATTER.format(now);
        log.info("Guarded incident retry using incident time range {} -> {}; guarded topics: {}",
                 raisedAfter, raisedBefore, guardedTopicRegistry.getGuardedTopics());
        if (guardedTopicRegistry.getGuardedTopics().isEmpty()) {
            log.warn("Guarded incident retry: no guarded topics are registered, so nothing will be retried. "
                         + "Check that the external task listeners subscribed through the topic recording client");
        }

        IncidentRetryContext retryContext = new IncidentRetryContext(authTokenGenerator.generate(), false);

        List<CamundaIncident> incidents = fetchLatestIncidentPerProcessInstance(
            retryContext.serviceAuthorization, raisedAfter, raisedBefore);
        List<CamundaIncident> toRetry = incidents.stream()
            .filter(incident -> isGuardedIncident(incident, retryContext.serviceAuthorization))
            .filter(incident -> claimFirstRetry(incident, retryContext.serviceAuthorization))
            .toList();

        log.info("Guarded incident retry: {} open incidents in window, {} to retry", incidents.size(), toRetry.size());
        if (!toRetry.isEmpty()) {
            retryIncidents(toRetry, retryContext);
        }

        log.info(
            "Guarded incident retry completed. Total={}, Success={}, Failed={}, caseIds={}",
            retryContext.totalRetries.get(),
            retryContext.successRetries.get(),
            retryContext.failedRetries.get(),
            retryContext.caseIds
        );
        return new ExternalTaskData();
    }

    private List<CamundaIncident> fetchLatestIncidentPerProcessInstance(String serviceAuthorization,
                                                                        String raisedAfter,
                                                                        String raisedBefore) {
        // newest first, so the first incident seen for a process instance is its latest
        Map<String, CamundaIncident> latestByProcessInstance = new LinkedHashMap<>();
        try {
            int firstResult = 0;
            List<CamundaIncident> page;
            do {
                page = camundaRuntimeApi.getOpenIncidentsRaisedBetween(
                    serviceAuthorization, true, FAILED_EXTERNAL_TASK_INCIDENT, raisedAfter, raisedBefore,
                    TENANT_ID, INCIDENT_TIMESTAMP, "desc", firstResult, PAGE_SIZE
                );
                page.forEach(incident -> latestByProcessInstance.putIfAbsent(incident.getProcessInstanceId(), incident));
                firstResult += PAGE_SIZE;
            } while (page.size() == PAGE_SIZE);
        } catch (Exception e) {
            log.error("Error fetching open incidents for guarded incident retry", e);
        }
        return new ArrayList<>(latestByProcessInstance.values());
    }

    private boolean isGuardedIncident(CamundaIncident incident, String serviceAuthorization) {
        String topic = resolveTopic(incident, serviceAuthorization);
        if (topic == null) {
            log.warn("Guarded incident retry skipping incident {} (externalTaskId={}): topic could not be resolved",
                     incident.getId(), incident.getConfiguration());
            return false;
        }
        boolean guarded = guardedTopicRegistry.isGuarded(topic);
        if (!guarded) {
            log.info("Guarded incident retry skipping incident {} (topic={}): not a retry guarded topic",
                     incident.getId(), topic);
        }
        return guarded;
    }

    private String resolveTopic(CamundaIncident incident, String serviceAuthorization) {
        if (StringUtils.isBlank(incident.getConfiguration())) {
            return null;
        }
        try {
            Map<String, Object> externalTask = camundaRuntimeApi.getExternalTask(
                serviceAuthorization, incident.getConfiguration());
            Object topic = externalTask == null ? null : externalTask.get(TOPIC_NAME);
            return topic == null ? null : String.valueOf(topic);
        } catch (Exception e) {
            log.warn("Could not resolve topic for incident {} (externalTaskId={})",
                     incident.getId(), incident.getConfiguration(), e);
            return null;
        }
    }

    /**
     * Records the incident's activity as retried on its process instance, returning false if that
     * activity was already retried by this run (since the daily run last cleared the marker) or the
     * marker could not be set. The marker is set before the retry: if this run dies in between, an
     * incident is missed rather than retried twice.
     */
    private boolean claimFirstRetry(CamundaIncident incident, String serviceAuthorization) {
        String processInstanceId = incident.getProcessInstanceId();
        String activityId = incident.getActivityId();
        if (StringUtils.isBlank(activityId)) {
            log.info("Guarded incident retry skipping incident {} (processInstanceId={}): no activity id",
                     incident.getId(), processInstanceId);
            return false;
        }
        CamundaVariableValue marker = fetchProcessVariables(processInstanceId, serviceAuthorization)
            .get(RETRIED_MARKER_VARIABLE);
        if (marker != null && activityId.equals(String.valueOf(marker.getValue()))) {
            log.info("Guarded incident retry skipping processInstanceId={}: activity {} already retried, "
                         + "leaving it to the daily run", processInstanceId, activityId);
            return false;
        }
        try {
            camundaRuntimeApi.setProcessVariable(
                serviceAuthorization,
                processInstanceId,
                RETRIED_MARKER_VARIABLE,
                new CamundaVariableValue().setValue(activityId).setType("String")
            );
            return true;
        } catch (Exception e) {
            log.warn("Could not mark processInstanceId={} as retried; not retrying it", processInstanceId, e);
            return false;
        }
    }

    private void clearRetriedMarker(String processInstanceId, String serviceAuthorization) {
        try {
            camundaRuntimeApi.deleteProcessVariable(serviceAuthorization, processInstanceId, RETRIED_MARKER_VARIABLE);
        } catch (Exception e) {
            log.warn("Could not clear retried marker for processInstanceId={}", processInstanceId, e);
        }
    }

    private void processAllIncidents(
        IncidentRetryContext retryContext,
        String incidentStartTime,
        String incidentEndTime,
        String incidentMessageLike
    ) {
        // Collect every matching process instance before retrying any of them. Retrying an incident resolves
        // it, so the instance stops matching withIncidents; paging by offset while retrying made the next page
        // skip the instances that moved up into the first page (2 Nov 2026: up to 50 skipped per extra page).
        List<String> processInstanceIds = fetchAllProcessInstanceIds(
            retryContext.serviceAuthorization, incidentStartTime, incidentEndTime, incidentMessageLike
        );
        log.info("Found {} process instances with incidents between {} and {}",
                 processInstanceIds.size(), incidentStartTime, incidentEndTime);

        for (int from = 0; from < processInstanceIds.size(); from += PAGE_SIZE) {
            List<String> batch = processInstanceIds.subList(from, Math.min(from + PAGE_SIZE, processInstanceIds.size()));

            log.info("Calling incidents for {} process instances from {}", batch.size(), from);

            List<CamundaIncident> incidents = getLatestIncidentsForProcessInstances(
                retryContext.serviceAuthorization,
                batch
            );

            log.info("Extracted {} incidents from {}", incidents.size(), from);

            if (!incidents.isEmpty()) {
                retryIncidents(
                    incidents,
                    retryContext
                );
            }
        }
    }

    private List<String> fetchAllProcessInstanceIds(
        String serviceAuthorization,
        String incidentStartTime,
        String incidentEndTime,
        String incidentMessageLike
    ) {
        Set<String> processInstanceIds = new LinkedHashSet<>();
        int firstResult = 0;
        List<CamundaProcessInstance> processInstancesBatch;

        do {
            log.info("Calling process instances for {}, {}, {}, {}",
                     incidentStartTime, incidentEndTime, incidentMessageLike, firstResult);
            processInstancesBatch = fetchProcessInstances(
                serviceAuthorization, incidentStartTime, incidentEndTime, incidentMessageLike, firstResult
            );
            log.info("Extracted {} process instances for {}, {}, {}, {}",
                     processInstancesBatch.size(), incidentStartTime, incidentEndTime, incidentMessageLike, firstResult);

            processInstancesBatch.stream()
                .map(CamundaProcessInstance::getId)
                .forEach(processInstanceIds::add);

            firstResult += PAGE_SIZE;
        } while (processInstancesBatch.size() == PAGE_SIZE);

        return new ArrayList<>(processInstanceIds);
    }

    private void retryIncidents(
        List<CamundaIncident> incidents,
        IncidentRetryContext retryContext
    ) {
        log.info("Retrying {} incidents across process instances", incidents.size());
        int poolSize = Math.min(MAX_THREADS, incidents.size());

        try (ForkJoinPool customThreadPool = new ForkJoinPool(poolSize)) {
            customThreadPool.submit(() ->
                                        incidents.parallelStream().forEach(incident ->
                                                                               handleIncidentRetry(incident, retryContext))
            ).get();
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.error("Incident retry execution was interrupted", ie);
        } catch (ExecutionException ee) {
            log.error("Error during parallel incident retries", ee.getCause());
        }
    }

    private void handleIncidentRetry(CamundaIncident incident, IncidentRetryContext retryContext) {
        retryContext.totalRetries.incrementAndGet();
        try {
            log.info("HandleIncidentRetry: calling retryIncidentSafely {}", incident.getId());
            if (retryIncidentSafely(
                incident,
                retryContext
            )) {
                retryContext.successRetries.incrementAndGet();
                log.info("Successfully retried incident {}: {}", incident.getId(), incident.getProcessInstanceId());
            } else {
                retryContext.failedRetries.incrementAndGet();
            }
        } catch (Exception e) {
            retryContext.failedRetries.incrementAndGet();
            log.error("Unexpected error retrying incident {}: {}", incident.getId(), e.getMessage(), e);
        }
    }

    /**
     * The failed task's full error details when the incident is a failed external task (the incident's
     * configuration is the external task id), followed by the incident message. Falls back to the
     * incident message alone if the details cannot be read.
     */
    private String resolveErrorText(CamundaIncident incident, String serviceAuthorization) {
        String message = incident.getIncidentMessage();
        if (!FAILED_EXTERNAL_TASK_INCIDENT_TYPE.equals(incident.getIncidentType())
            || StringUtils.isBlank(incident.getConfiguration())) {
            return message;
        }
        try {
            String details = camundaRuntimeApi.getExternalTaskErrorDetails(incident.getConfiguration(), serviceAuthorization);
            return StringUtils.isBlank(details) ? message : details + "\n" + StringUtils.defaultString(message);
        } catch (Exception e) {
            log.warn("Could not read error details for external task {} (incident {}): {}",
                     incident.getConfiguration(), incident.getId(), e.getMessage());
            return message;
        }
    }

    private String resolveStartTime(String incidentStartTime) {
        return (incidentStartTime == null || incidentStartTime.isBlank())
            ? INCIDENT_FORMATTER.format(Instant.now().minus(24, ChronoUnit.HOURS))
            : incidentStartTime;
    }

    private String resolveEndTime(String incidentEndTime) {
        return (incidentEndTime == null || incidentEndTime.isBlank())
            ? INCIDENT_FORMATTER.format(Instant.now())
            : incidentEndTime;
    }

    private List<CamundaProcessInstance> fetchProcessInstances(String serviceAuthorization,
                                                           String incidentStartTime,
                                                           String incidentEndTime,
                                                           String incidentMessageLike,
                                                           int firstResult) {
        try {
            Map<String, Object> filters = new HashMap<>();
            filters.put("withIncidents", true);
            filters.put("unfinished", true);
            filters.put("executedActivityAfter", incidentStartTime);
            filters.put("executedActivityBefore", incidentEndTime); //"executedActivityBefore": "2025-09-17T16:20:05.471+0000",
            filters.put("tenantIdIn", List.of("civil"));
            if (StringUtils.isNotEmpty(incidentMessageLike)) {
                filters.put("incidentMessageLike", incidentMessageLike);
            }
            return camundaRuntimeApi.queryProcessInstances(
                serviceAuthorization,
                firstResult,
                IncidentRetryEventHandler.PAGE_SIZE,
                "instanceId",
                "desc",
                filters
            );
        } catch (Exception e) {
            log.error("Error fetching unfinished process instances", e);
            return Collections.emptyList();
        }
    }

    private boolean retryIncidentSafely(CamundaIncident incident, IncidentRetryContext retryContext) {
        String processInstanceId = incident.getProcessInstanceId();
        Map<String, CamundaVariableValue> processVariables = fetchProcessVariables(processInstanceId, retryContext.serviceAuthorization);
        String incidentCaseId = resolveVariable(processVariables, CASE_ID_VARIABLE);
        String stateId = resolveVariable(processVariables, STATE_ID_VARIABLE);
        String lastEventId = resolveVariable(processVariables, EVENT_ID_VARIABLE);

        if (retryContext.clearRetryMarker && processVariables.containsKey(RETRIED_MARKER_VARIABLE)) {
            clearRetriedMarker(processInstanceId, retryContext.serviceAuthorization);
        }

        try {
            String failedActivityId = incident.getActivityId();
            retryContext.caseIds.add(incidentCaseId);

            String jobId = incident.getConfiguration();

            log.info(
                "Retrying incident {} for processInstanceId={} (jobId={}, caseId={}, activityId={})",
                incident.getId(), processInstanceId, jobId, incidentCaseId, failedActivityId
            );

            // The incident message is cut off before CCD's callbackErrors, so read the task's full error
            // details for the already-processed check and the NOT RETRYABLE label (DTSCCI-7107).
            String errorText = resolveErrorText(incident, retryContext.serviceAuthorization);
            boolean alreadyProcessed = errorText != null && ALREADY_PROCESSED_PATTERN.matcher(errorText).find();
            String notRetryableError = alreadyProcessed ? null : CallbackFailureClassifier.notRetryableCallbackError(errorText);
            if (notRetryableError != null) {
                log.info(
                    "Not retrying incident {} for processInstanceId={} (caseId={}, activityId={}): {}",
                    incident.getId(), processInstanceId, incidentCaseId, failedActivityId, notRetryableError
                );
                retryContext.stuckCasesForManualIntervention.add(new StuckCaseSummaryItem(
                    incidentCaseId,
                    defaultIfBlank(incident.getId()),
                    defaultIfBlank(processInstanceId),
                    defaultIfBlank(failedActivityId)
                ));
                retryContext.trackedStuckCaseIds.add(incidentCaseId);
                trackStuckCaseEvent(incident, incidentCaseId, stateId, lastEventId, "not_retryable", notRetryableError);
                return false;
            }
            boolean retrySucceeded;
            if (alreadyProcessed) {
                retrySucceeded = completeAlreadyProcessedIncident(
                    incident.getProcessInstanceId(),
                    retryContext.serviceAuthorization,
                    failedActivityId
                );
            } else {
                retrySucceeded = retryProcessInstance(processInstanceId, retryContext.serviceAuthorization, failedActivityId);
            }

            if (!retrySucceeded) {
                retryContext.stuckCasesForManualIntervention.add(new StuckCaseSummaryItem(
                    incidentCaseId,
                    defaultIfBlank(incident.getId()),
                    defaultIfBlank(processInstanceId),
                    defaultIfBlank(failedActivityId)
                ));
                retryContext.trackedStuckCaseIds.add(incidentCaseId);
                trackStuckCaseEventForDailyRun(retryContext, incident, incidentCaseId, stateId, lastEventId, "retry_failed", null);
                return false;
            }

            if (hasOpenIncident(processInstanceId, incident.getId(), retryContext.serviceAuthorization)) {
                retryContext.stuckCasesForManualIntervention.add(new StuckCaseSummaryItem(
                    incidentCaseId,
                    defaultIfBlank(incident.getId()),
                    defaultIfBlank(processInstanceId),
                    defaultIfBlank(failedActivityId)
                ));
                retryContext.trackedStuckCaseIds.add(incidentCaseId);
                trackStuckCaseEventForDailyRun(retryContext, incident, incidentCaseId, stateId, lastEventId, "retry_validation_failed", null);
                return false;
            }

            log.info(
                "Retries reset for job {} (processInstanceId={}, caseId={})",
                jobId,
                processInstanceId,
                incidentCaseId
            );
            return true;
        } catch (Exception e) {
            retryContext.stuckCasesForManualIntervention.add(new StuckCaseSummaryItem(
                incidentCaseId,
                defaultIfBlank(incident.getId()),
                defaultIfBlank(processInstanceId),
                defaultIfBlank(incident.getActivityId())
            ));
            retryContext.trackedStuckCaseIds.add(incidentCaseId);
            trackStuckCaseEventForDailyRun(retryContext, incident, incidentCaseId, stateId, lastEventId, "retry_failed_exception", e.getMessage());
            log.error(
                "Error retrying incident {} (processInstanceId={}): {}",
                incident.getId(),
                incident.getProcessInstanceId(),
                e.getMessage(),
                e
            );
            return false;
        }
    }

    private boolean hasOpenIncident(String processInstanceId, String originalIncidentId, String serviceAuthorization) {
        try {
            List<CamundaIncident> incidents = camundaRuntimeApi.getLatestOpenIncidentForProcessInstance(
                serviceAuthorization,
                true,
                processInstanceId,
                INCIDENT_TIMESTAMP,
                "desc",
                1
            );
            if (incidents.isEmpty()) {
                return false;
            }

            CamundaIncident latestIncident = incidents.get(0);
            log.info(
                "Open incident {} still exists for processInstanceId={} after retry (originalIncidentId={})",
                latestIncident.getId(),
                processInstanceId,
                originalIncidentId
            );
            return true;
        } catch (Exception e) {
            log.warn("Could not verify incident clearance for processInstanceId={}", processInstanceId, e);
            return true;
        }
    }

    private boolean completeAlreadyProcessedIncident(String processInstanceId, String serviceAuthorization, String failedActivityId) {
        try {
            log.info("Completing incident for processInstance {} (already processed)",
                      processInstanceId);

            Map<String, Object> modificationRequest = new HashMap<>();
            modificationRequest.put("skipCustomListeners", true);
            modificationRequest.put("skipIoMappings", false);

            List<Map<String, Object>> instructions = new ArrayList<>();
            Map<String, Object> startAfterInstruction = new HashMap<>();
            startAfterInstruction.put("type", "startAfterActivity");
            startAfterInstruction.put(ACTIVITY_ID, failedActivityId);
            instructions.add(startAfterInstruction);

            modificationRequest.put("instructions", instructions);

            camundaRuntimeApi.modifyProcessInstance(
                serviceAuthorization,
                processInstanceId,
                modificationRequest
            );

            log.info("Successfully completed activity {} for process instance {}", failedActivityId, processInstanceId);
            return true;

        } catch (Exception e) {
            log.error("Failed to complete already processed activity {} for processInstance {}: {}",
                      failedActivityId, processInstanceId, e.getMessage(), e);
            return false;
        }
    }

    private boolean retryProcessInstance(String processInstanceId, String serviceAuthorization, String failedActivityId) {
        Map<String, Object> modificationRequest = new HashMap<>();
        modificationRequest.put("skipCustomListeners", true);
        modificationRequest.put("skipIoMappings", false);

        List<Map<String, Object>> instructions = new ArrayList<>();
        Map<String, Object> cancelInstruction = new HashMap<>();
        cancelInstruction.put("type", "cancel");
        cancelInstruction.put(ACTIVITY_ID, failedActivityId);
        instructions.add(cancelInstruction);

        Map<String, Object> startBeforeInstruction = new HashMap<>();
        startBeforeInstruction.put("type", "startBeforeActivity");
        startBeforeInstruction.put(ACTIVITY_ID, failedActivityId);
        instructions.add(startBeforeInstruction);

        modificationRequest.put("instructions", instructions);

        try {
            camundaRuntimeApi.modifyProcessInstance(
                serviceAuthorization,
                processInstanceId,
                modificationRequest
            );
            log.info("Process instance {} successfully modified to retry activity {}", processInstanceId, failedActivityId);
            return true;
        } catch (Exception e) {
            log.error("Failed to retry activity {} for processInstanceId={}: {}", failedActivityId, processInstanceId, e.getMessage(), e);
            return false;
        }
    }

    private Map<String, CamundaVariableValue> fetchProcessVariables(String processInstanceId, String serviceAuthorization) {
        try {
            return camundaRuntimeApi.getProcessVariables(
                processInstanceId,
                serviceAuthorization
            );
        } catch (Exception e) {
            log.warn("Could not fetch process variables for processInstanceId={}", processInstanceId, e);
        }
        return Collections.emptyMap();
    }

    private String resolveVariable(Map<String, CamundaVariableValue> variables, String variableName) {
        if (variables.containsKey(variableName) && variables.get(variableName).getValue() != null) {
            return String.valueOf(variables.get(variableName).getValue());
        }
        return UNKNOWN;
    }

    /**
     * The short-interval run sends no stuck-case events: a failed attempt keeps its marker, so the
     * daily run retries the instance and reports it if it still fails.
     */
    private void trackStuckCaseEventForDailyRun(IncidentRetryContext retryContext,
                                                CamundaIncident incident,
                                                String caseId,
                                                String stateId,
                                                String lastEventId,
                                                String retryStatus,
                                                String retryFailureReason) {
        if (retryContext.clearRetryMarker) {
            trackStuckCaseEvent(incident, caseId, stateId, lastEventId, retryStatus, retryFailureReason);
        }
    }

    private void trackStuckCaseEvent(CamundaIncident incident,
                                     String caseId,
                                     String stateId,
                                     String lastEventId,
                                     String retryStatus,
                                     String retryFailureReason) {
        Map<String, String> additionalProperties = new HashMap<>();
        additionalProperties.put("processInstanceId", defaultIfBlank(incident.getProcessInstanceId()));
        additionalProperties.put("incidentId", defaultIfBlank(incident.getId()));
        additionalProperties.put("incidentMessage", defaultIfBlank(incident.getIncidentMessage()));
        additionalProperties.put(STATE_ID_VARIABLE, defaultIfBlank(stateId));
        additionalProperties.put("lastEventId", defaultIfBlank(lastEventId));
        additionalProperties.put("failedActivityId", defaultIfBlank(incident.getActivityId()));
        additionalProperties.put("retryStatus", retryStatus);
        additionalProperties.put("retryExhausted", Boolean.TRUE.toString());
        additionalProperties.put("jobId", defaultIfBlank(incident.getConfiguration()));
        if (StringUtils.isNotBlank(retryFailureReason)) {
            additionalProperties.put("retryFailureReason", retryFailureReason);
        }

        caseTaskTrackingService.trackCaseTask(
            defaultIfBlank(caseId),
            STUCK_CASE_EVENT_TYPE,
            STUCK_CASE_EVENT_NAME,
            additionalProperties
        );
    }

    private void trackStuckCasesFromSearchResults(Set<CaseDetails> stuckCases, IncidentRetryContext retryContext) {
        stuckCases.stream()
            .map(CaseDetails::getId)
            .filter(Objects::nonNull)
            .map(String::valueOf)
            .sorted()
            .filter(retryContext.trackedStuckCaseIds::add)
            .forEach(caseId -> trackStuckCaseSearchResultEvent(caseId, retryContext.serviceAuthorization));
    }

    private void trackStuckCaseSearchResultEvent(String caseId, String serviceAuthorization) {
        StuckCaseSearchEnrichment enrichment = enrichStuckCaseFromSearch(caseId, serviceAuthorization);
        Map<String, String> additionalProperties = new HashMap<>();
        additionalProperties.put("processInstanceId", enrichment.processInstanceId());
        additionalProperties.put("incidentId", enrichment.incidentId());
        additionalProperties.put("incidentMessage", enrichment.incidentMessage());
        additionalProperties.put(STATE_ID_VARIABLE, enrichment.stateId());
        additionalProperties.put("lastEventId", enrichment.lastEventId());
        additionalProperties.put("failedActivityId", enrichment.failedActivityId());
        additionalProperties.put("retryStatus", enrichment.retryStatus());
        additionalProperties.put("retryExhausted", Boolean.FALSE.toString());
        additionalProperties.put("jobId", UNKNOWN);

        caseTaskTrackingService.trackCaseTask(
            caseId,
            STUCK_CASE_EVENT_TYPE,
            STUCK_CASE_EVENT_NAME,
            additionalProperties
        );
    }

    private StuckCaseSearchEnrichment enrichStuckCaseFromSearch(String caseId, String serviceAuthorization) {
        try {
            CaseDetails caseDetails = coreCaseDataService.getCase(Long.parseLong(caseId));
            CaseData caseData = caseDetailsConverter.toCaseData(caseDetails);
            BusinessProcess businessProcess = caseData.getBusinessProcess();

            String processInstanceId = businessProcess != null
                ? defaultIfBlank(businessProcess.getProcessInstanceId())
                : UNKNOWN;
            String failedActivityId = businessProcess != null
                ? defaultIfBlank(businessProcess.getActivityId())
                : UNKNOWN;
            String lastEventId = businessProcess != null
                ? defaultIfBlank(businessProcess.getCamundaEvent())
                : UNKNOWN;
            String stateId = caseData.getCcdState() != null ? caseData.getCcdState().name() : UNKNOWN;

            if (UNKNOWN.equals(processInstanceId)) {
                return new StuckCaseSearchEnrichment(
                    UNKNOWN,
                    UNKNOWN,
                    SEARCH_RESULT_INCIDENT_MESSAGE,
                    stateId,
                    lastEventId,
                    failedActivityId,
                    "stuck_case_no_process_instance"
                );
            }

            List<CamundaIncident> incidents = camundaRuntimeApi.getLatestOpenIncidentForProcessInstance(
                serviceAuthorization,
                true,
                processInstanceId,
                INCIDENT_TIMESTAMP,
                "desc",
                1
            );

            if (incidents.isEmpty()) {
                return new StuckCaseSearchEnrichment(
                    processInstanceId,
                    UNKNOWN,
                    SEARCH_RESULT_INCIDENT_MESSAGE,
                    stateId,
                    lastEventId,
                    failedActivityId,
                    "stuck_case_no_open_incident"
                );
            }

            CamundaIncident incident = incidents.get(0);
            String resolvedFailedActivityId = !UNKNOWN.equals(defaultIfBlank(incident.getActivityId()))
                ? defaultIfBlank(incident.getActivityId())
                : failedActivityId;
            return new StuckCaseSearchEnrichment(
                processInstanceId,
                defaultIfBlank(incident.getId()),
                defaultIfBlank(incident.getIncidentMessage()),
                stateId,
                lastEventId,
                resolvedFailedActivityId,
                "stuck_case_open_incident"
            );
        } catch (Exception e) {
            log.warn("Could not enrich stuck case {} from search results", caseId, e);
            return new StuckCaseSearchEnrichment(
                UNKNOWN,
                UNKNOWN,
                SEARCH_RESULT_INCIDENT_MESSAGE,
                UNKNOWN,
                UNKNOWN,
                UNKNOWN,
                "stuck_case_enrichment_failed"
            );
        }
    }

    private void trackDailyStuckCasesSummary(String incidentStartTime,
                                             String incidentEndTime,
                                             Set<CaseDetails> stuckCases,
                                             IncidentRetryContext retryContext) {
        if (stuckCases.isEmpty()) {
            return;
        }

        List<String> stuckCaseIds = stuckCases.stream()
            .map(CaseDetails::getId)
            .filter(Objects::nonNull)
            .map(String::valueOf)
            .distinct()
            .sorted()
            .toList();

        Set<String> incidentIds = ConcurrentHashMap.newKeySet();
        Set<String> processInstanceIds = ConcurrentHashMap.newKeySet();
        Set<String> failedActivityIds = ConcurrentHashMap.newKeySet();

        retryContext.stuckCasesForManualIntervention.forEach(item -> {
            addIfKnown(incidentIds, item.incidentId());
            addIfKnown(processInstanceIds, item.processInstanceId());
            addIfKnown(failedActivityIds, item.failedActivityId());
        });

        stuckCaseIds.forEach(caseId -> {
            StuckCaseSearchEnrichment enrichment = enrichStuckCaseFromSearch(caseId, retryContext.serviceAuthorization);
            addIfKnown(incidentIds, enrichment.incidentId());
            addIfKnown(processInstanceIds, enrichment.processInstanceId());
            addIfKnown(failedActivityIds, enrichment.failedActivityId());
        });

        List<String> failedIncidentIds = incidentIds.stream()
            .sorted()
            .toList();

        List<String> failedProcessInstanceIds = processInstanceIds.stream()
            .sorted()
            .toList();

        List<String> failedActivityIdList = failedActivityIds.stream()
            .sorted()
            .toList();

        Map<String, String> additionalProperties = new HashMap<>();
        additionalProperties.put("incidentStartTime", incidentStartTime);
        additionalProperties.put("incidentEndTime", incidentEndTime);
        additionalProperties.put("manualInterventionRequired", Boolean.TRUE.toString());
        additionalProperties.put("stuckCaseCount", String.valueOf(stuckCaseIds.size()));
        additionalProperties.put("failedIncidentCount", String.valueOf(failedIncidentIds.size()));
        additionalProperties.put("totalRetries", String.valueOf(retryContext.totalRetries.get()));
        additionalProperties.put("successRetries", String.valueOf(retryContext.successRetries.get()));
        additionalProperties.put("failedRetries", String.valueOf(retryContext.failedRetries.get()));
        additionalProperties.put("caseIds", String.join(",", stuckCaseIds));
        additionalProperties.put("incidentIds", String.join(",", failedIncidentIds));
        additionalProperties.put("processInstanceIds", String.join(",", failedProcessInstanceIds));
        additionalProperties.put("failedActivityIds", String.join(",", failedActivityIdList));

        log.info(
            "Incident retry daily summary: Found {} stuck case(s) requiring manual intervention with ids {}",
            stuckCaseIds.size(),
            stuckCaseIds
        );

        caseTaskTrackingService.trackCaseTask(
            MULTIPLE_CASES,
            STUCK_CASE_DAILY_EVENT_TYPE,
            STUCK_CASE_DAILY_EVENT_NAME,
            additionalProperties
        );
    }

    private void addIfKnown(Set<String> target, String value) {
        if (StringUtils.isNotBlank(value) && !UNKNOWN.equals(value)) {
            target.add(value);
        }
    }

    private String defaultIfBlank(String value) {
        return StringUtils.isBlank(value) ? UNKNOWN : value;
    }

    private List<CamundaIncident> getLatestIncidentsForProcessInstances(
        String serviceAuthorization,
        List<String> processInstanceIds
    ) {
        return processInstanceIds.stream()
            .map(processInstanceId -> {
                try {
                    // Call the API for a single process instance
                    List<CamundaIncident> incidents = camundaRuntimeApi.getLatestOpenIncidentForProcessInstance(
                        serviceAuthorization,
                        true,                   // open incidents only
                        processInstanceId,       // single process instance
                        INCIDENT_TIMESTAMP,      // use default sortBy
                        "desc",                  // use default sortOrder
                        1                        // use default maxResults
                    );
                    CamundaIncident incidentDto = incidents.isEmpty() ? null : incidents.get(0);
                    if (incidentDto != null) {
                        log.info("Fetched incident {} for process instance {}", incidentDto.getId(), processInstanceId);
                    } else {
                        log.info("No incidents found for process instance {}", processInstanceId);
                    }
                    return incidentDto;
                } catch (Exception e) {
                    log.error("Error fetching latest incident for process instance {}", processInstanceId, e);
                    return null;
                }
            })
            .filter(Objects::nonNull)
            .toList();
    }
}
