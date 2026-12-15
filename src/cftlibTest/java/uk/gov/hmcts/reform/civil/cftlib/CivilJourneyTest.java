package uk.gov.hmcts.reform.civil.cftlib;

import lombok.SneakyThrows;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import uk.gov.hmcts.reform.civil.cftlib.support.CaseCopies;
import uk.gov.hmcts.reform.civil.cftlib.support.CcdEvents;
import uk.gov.hmcts.reform.civil.cftlib.support.ShowConditions;
import uk.gov.hmcts.reform.civil.documentmanagement.SecuredDocumentManagementService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.rse.ccd.lib.Database;
import uk.gov.hmcts.rse.ccd.lib.test.CftlibTest;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * What a test of civil's journeys on the local stack needs: users who submit events as ExUI would, and a view of
 * what the events did to the case, its business process and its work allocation tasks.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class CivilJourneyTest extends CftlibTest {

    static final String CLAIMANT_SOLICITOR = "hmcts.civil+organisation.1.solicitor.1@gmail.com";
    static final String DEFENDANT_SOLICITOR = "hmcts.civil+organisation.2.solicitor.1@gmail.com";
    static final String JUDGE = "4917924EMP-@ejudiciary.net";
    static final String HEARING_CENTRE_ADMIN = "hearing_center_admin_reg1@justice.gov.uk";
    static final String CIVIL_SERVICE = "http://localhost:4000";
    static final Duration WAIT = Duration.ofMinutes(2);

    private static final Map<String, CcdEvents.User> USERS = new ConcurrentHashMap<>();
    private static ShowConditions showConditions;

    @Autowired
    protected UserService userService;
    @Autowired
    protected SecuredDocumentManagementService documentManagementService;

    private final HttpClient client = HttpClient.newHttpClient();

    /**
     * A user signed in to the IDAM simulator, by email.
     */
    protected CcdEvents.User user(String email) {
        return USERS.computeIfAbsent(email, key -> {
            String authorisation = userService.getAccessToken(key, "password");
            return new CcdEvents.User(userService.getUserInfo(authorisation).getUid(), authorisation);
        });
    }

    /**
     * Submits events as ExUI would, refusing answers to fields the definitions hide.
     */
    protected CcdEvents ccd() {
        return new CcdEvents(showConditions(), () -> cftlib().generateDummyS2SToken("xui_webapp"));
    }

    protected CaseCopies copies() {
        return new CaseCopies(cftlib());
    }

    private static synchronized ShowConditions showConditions() {
        if (showConditions == null) {
            showConditions = ShowConditions.fromDefinitions(
                Path.of(System.getenv("CIVIL_CFTLIB_CCD_DEFINITIONS_DIR")));
        }
        return showConditions;
    }

    /**
     * Calls this service, as the payment service or a test's set up does.
     */
    @SneakyThrows
    protected void callCivilService(String method, String path, String authorisation, String service, String body) {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(CIVIL_SERVICE + path))
            .header("Content-Type", "application/json")
            .header("ServiceAuthorization", cftlib().generateDummyS2SToken(service))
            .method(method, body == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (authorisation != null) {
            request.header("Authorization", authorisation);
        }
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(method + " " + path + ": " + response.body()).isLessThan(300);
    }

    /**
     * Waits until the business process the last event started has finished in Camunda, and the case is in a state.
     */
    protected void awaitFinished(long reference, String camundaEvent, String state) {
        await().atMost(WAIT).pollInterval(Duration.ofMillis(500)).untilAsserted(() -> {
            assertThat(businessProcess(reference)).isEqualTo(camundaEvent + " FINISHED");
            assertThat(caseState(reference)).isEqualTo(state);
        });
    }

    /**
     * Waits until work allocation has made exactly these tasks for the case, each as its type, the role category
     * it is for and its state.
     */
    protected void awaitTasks(long reference, String... tasks) {
        await().atMost(WAIT).untilAsserted(() -> {
            cftlib().deliverCaseEvents();
            assertThat(tasks(reference)).containsExactlyInAnyOrder(tasks);
        });
    }

    /**
     * Waits until work allocation has made a task for the case, given as its type, the role category it is for
     * and its state.
     */
    protected void awaitTask(long reference, String task) {
        await().atMost(WAIT).untilAsserted(() -> {
            cftlib().deliverCaseEvents();
            assertThat(tasks(reference)).contains(task);
        });
    }

    protected String caseState(long reference) {
        return query("select state from case_data where reference = ?", reference).get(0);
    }

    protected String businessProcess(long reference) {
        return query("select concat(data->'businessProcess'->>'camundaEvent', ' ', data->'businessProcess'->>'status')"
                         + " from case_data where reference = ?", reference).get(0);
    }

    protected List<String> caseEvents(long reference) {
        return query("select e.event_id from case_event e join case_data c on c.id = e.case_data_id"
                         + " where c.reference = ? order by e.id", reference);
    }

    @SneakyThrows
    protected List<String> tasks(long reference) {
        try (var connection = DriverManager.getConnection(
            "jdbc:postgresql://localhost:6432/cft_task_db", "postgres", "postgres");
             var statement = connection.prepareStatement(
                 "select concat(task_type, ' ', role_category, ' ', state) from cft_task_db.tasks where case_id = ?"
                     + " order by created")) {
            statement.setString(1, Long.toString(reference));
            return rows(statement);
        }
    }

    @SneakyThrows
    private List<String> query(String sql, long reference) {
        try (var connection = cftlib().getConnection(Database.Datastore);
             var statement = connection.prepareStatement(sql)) {
            statement.setLong(1, reference);
            return rows(statement);
        }
    }

    @SneakyThrows
    private static List<String> rows(java.sql.PreparedStatement statement) {
        List<String> rows = new ArrayList<>();
        var results = statement.executeQuery();
        while (results.next()) {
            rows.add(results.getString(1));
        }
        return rows;
    }
}
