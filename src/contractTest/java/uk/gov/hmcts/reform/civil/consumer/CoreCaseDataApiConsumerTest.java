package uk.gov.hmcts.reform.civil.consumer;

import au.com.dius.pact.consumer.dsl.PactDslJsonArray;
import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslRequestWithPath;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.MockServerConfig;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import uk.gov.hmcts.reform.ccd.client.CoreCaseDataApi;
import uk.gov.hmcts.reform.ccd.client.model.CaseDataContent;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.ccd.client.model.Event;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;
import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.JURISDICTION;

@PactTestFor(providerName = "ccdDataStoreAPI_Cases")
@MockServerConfig(hostInterface = "localhost", port = "4453")
@TestPropertySource(properties = "core_case_data.api.url=http://localhost:4453")
class CoreCaseDataApiConsumerTest extends BaseContractTest {

    private static final long ID = 1583841721773828L;
    private static final String REFERENCE = Long.toString(ID);
    private static final String USER = "civil-user";
    private static final String CASEWORKER = "/caseworkers/civil-user/jurisdictions/CIVIL/case-types/CIVIL";
    private static final String CITIZEN = "/citizens/civil-user/jurisdictions/CIVIL/case-types/CIVIL";
    private static final String CREATE = "CREATE_CLAIM";
    private static final String UPDATE = "CLAIMANT_RESPONSE";
    private static final String TOKEN = "civil-event-token";
    private static final String SEARCH = "{\"query\":{\"match\":{\"reference\":\"1583841721773828\"}}}";

    @Autowired
    private CoreCaseDataApi client;

    private PactDslRequestWithPath request(PactDslWithProvider builder, String description, String method, String path) {
        return builder.given("A Civil case is available to the authorised user")
            .uponReceiving(description).path(path).method(method)
            .headers(AUTHORIZATION_HEADER, AUTHORIZATION_TOKEN, SERVICE_AUTHORIZATION_HEADER, SERVICE_AUTH_TOKEN);
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact getCase(PactDslWithProvider builder) {
        return request(builder, "read a Civil case by reference", "GET", "/cases/" + REFERENCE)
            .headers(AUTHORIZATION_HEADER, AUTHORIZATION_TOKEN, SERVICE_AUTHORIZATION_HEADER, SERVICE_AUTH_TOKEN,
                     "experimental", "true")
            .willRespondWith().status(200).body(new PactDslJsonBody()
                .stringMatcher("id", "[0-9]{16}", REFERENCE)
                .object("data").stringType("legacyCaseReference", "000MC001").closeObject()).toPact();
    }

    @Test
    @PactTestFor(pactMethod = "getCase")
    void readsCase() {
        var result = client.getCase(AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, REFERENCE);
        assertThat(result.getId()).isEqualTo(ID);
        assertThat(result.getData()).containsEntry("legacyCaseReference", "000MC001");
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact searchCases(PactDslWithProvider builder) {
        return request(builder, "search Civil cases by reference", "POST", "/searchCases")
            .query("ctid=CIVIL").body(SEARCH, "application/json")
            .willRespondWith().status(200).body(new PactDslJsonBody().integerType("total", 1)
                .minArrayLike("cases", 1).integerType("id", ID).closeObject().closeArray()).toPact();
    }

    @Test
    @PactTestFor(pactMethod = "searchCases")
    void searchesCases() {
        var results = client.searchCases(AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, CASE_TYPE, SEARCH);
        assertThat(results.getTotal()).isEqualTo(1);
        assertThat(results.getCases()).extracting(CaseDetails::getId).containsExactly(ID);
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact searchForCaseworker(PactDslWithProvider builder) {
        return request(builder, "find caseworker cases by SDT request ID", "GET", CASEWORKER + "/cases")
            .query("case.sdtRequestIdFromSdt=SDT123")
            .willRespondWith().status(200).body(new PactDslJsonArray().object().integerType("id", ID).closeObject())
            .toPact();
    }

    @Test
    @PactTestFor(pactMethod = "searchForCaseworker")
    void searchesCaseworkerCases() {
        var cases = client.searchForCaseworker(AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE,
                                               Map.of("case.sdtRequestIdFromSdt", "SDT123"));
        assertThat(cases).extracting(CaseDetails::getId).containsExactly(ID);
    }

    private RequestResponsePact start(PactDslWithProvider builder, String description, String path, String event) {
        var response = new PactDslJsonBody().stringType("token", TOKEN).stringValue("event_id", event);
        response.object("case_details").object("case_data").closeObject().closeObject();
        return request(builder, description, "GET", path + "/event-triggers/" + event + "/token")
            .willRespondWith().status(200)
            .body(response).toPact();
    }

    private RequestResponsePact submit(PactDslWithProvider builder, String description, String path, String event) {
        return request(builder, description, "POST", path).query("ignore-warning=true")
            .body("""
                {"event":{"id":"%s"},"event_token":"civil-event-token","ignore_warning":false,
                 "data":{"legacyCaseReference":"000MC001"}}
                """.formatted(event), "application/json")
            .willRespondWith().status(201).body(new PactDslJsonBody().integerType("id", ID)).toPact();
    }

    private CaseDataContent submission(String event) {
        return CaseDataContent.builder().event(Event.builder().id(event).build()).eventToken(TOKEN)
            .data(Map.of("legacyCaseReference", "000MC001")).build();
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact startForCaseworker(PactDslWithProvider builder) {
        return start(builder, "start a Civil case creation as a caseworker",
                      CASEWORKER, CREATE);
    }

    @Test
    @PactTestFor(pactMethod = "startForCaseworker")
    void verifiesStartForCaseworker() {
        var result = client.startForCaseworker(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, CREATE);
        assertThat(result.getToken()).isEqualTo(TOKEN);
        assertThat(result.getCaseDetails().getData()).isNotNull();
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact submitForCaseworker(PactDslWithProvider builder) {
        return submit(builder, "submit a Civil case creation as a caseworker",
                      CASEWORKER + "/cases", CREATE);
    }

    @Test
    @PactTestFor(pactMethod = "submitForCaseworker")
    void verifiesSubmitForCaseworker() {
        var result = client.submitForCaseworker(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, true, submission(CREATE));
        assertThat(result.getId()).isEqualTo(ID);
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact startEventForCaseWorker(PactDslWithProvider builder) {
        return start(builder, "start a Civil case event as a caseworker",
                      CASEWORKER + "/cases/" + REFERENCE, UPDATE);
    }

    @Test
    @PactTestFor(pactMethod = "startEventForCaseWorker")
    void verifiesStartEventForCaseWorker() {
        var result = client.startEventForCaseWorker(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, REFERENCE, UPDATE);
        assertThat(result.getToken()).isEqualTo(TOKEN);
        assertThat(result.getCaseDetails().getData()).isNotNull();
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact submitEventForCaseWorker(PactDslWithProvider builder) {
        return submit(builder, "submit a Civil case event as a caseworker",
                      CASEWORKER + "/cases/" + REFERENCE + "/events", UPDATE);
    }

    @Test
    @PactTestFor(pactMethod = "submitEventForCaseWorker")
    void verifiesSubmitEventForCaseWorker() {
        var result = client.submitEventForCaseWorker(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, REFERENCE, true, submission(UPDATE));
        assertThat(result.getId()).isEqualTo(ID);
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact startForCitizen(PactDslWithProvider builder) {
        return start(builder, "start a Civil case creation as a citizen",
                      CITIZEN, CREATE);
    }

    @Test
    @PactTestFor(pactMethod = "startForCitizen")
    void verifiesStartForCitizen() {
        var result = client.startForCitizen(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, CREATE);
        assertThat(result.getToken()).isEqualTo(TOKEN);
        assertThat(result.getCaseDetails().getData()).isNotNull();
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact submitForCitizen(PactDslWithProvider builder) {
        return submit(builder, "submit a Civil case creation as a citizen",
                      CITIZEN + "/cases", CREATE);
    }

    @Test
    @PactTestFor(pactMethod = "submitForCitizen")
    void verifiesSubmitForCitizen() {
        var result = client.submitForCitizen(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, true, submission(CREATE));
        assertThat(result.getId()).isEqualTo(ID);
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact startEventForCitizen(PactDslWithProvider builder) {
        return start(builder, "start a Civil case event as a citizen",
                      CITIZEN + "/cases/" + REFERENCE, UPDATE);
    }

    @Test
    @PactTestFor(pactMethod = "startEventForCitizen")
    void verifiesStartEventForCitizen() {
        var result = client.startEventForCitizen(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, REFERENCE, UPDATE);
        assertThat(result.getToken()).isEqualTo(TOKEN);
        assertThat(result.getCaseDetails().getData()).isNotNull();
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact submitEventForCitizen(PactDslWithProvider builder) {
        return submit(builder, "submit a Civil case event as a citizen",
                      CITIZEN + "/cases/" + REFERENCE + "/events", UPDATE);
    }

    @Test
    @PactTestFor(pactMethod = "submitEventForCitizen")
    void verifiesSubmitEventForCitizen() {
        var result = client.submitEventForCitizen(
            AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, USER, JURISDICTION, CASE_TYPE, REFERENCE, true, submission(UPDATE));
        assertThat(result.getId()).isEqualTo(ID);
    }
}
