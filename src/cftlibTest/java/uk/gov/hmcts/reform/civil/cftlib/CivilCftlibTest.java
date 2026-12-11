package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import uk.gov.hmcts.reform.ccd.client.CoreCaseDataApi;
import uk.gov.hmcts.reform.civil.documentmanagement.SecuredDocumentManagementService;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.documentmanagement.model.PDF;
import uk.gov.hmcts.reform.civil.enums.AllocatedTrack;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.hearing.CategoryType;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.civil.service.hearings.CaseCategoriesService;
import uk.gov.hmcts.reform.civil.model.hearingvalues.CaseCategoryModel;
import uk.gov.hmcts.rse.ccd.lib.Database;
import uk.gov.hmcts.rse.ccd.lib.test.CftlibTest;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * The local stack bootWithCCD runs civil on: CCD with civil's definitions, Camunda with civil's business processes,
 * and cftlib's stand-ins for the platform services outside CCD.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CivilCftlibTest extends CftlibTest {

    private static final String SOLICITOR = "hmcts.civil+organisation.1.solicitor.1@gmail.com";
    private static final String SYSTEM_UPDATE = "civil-system-update@mailnesia.com";
    private static final String PASSWORD = "password";
    // cftlib's runtime, which serves IDAM's /loginUser for tests over the IDAM simulator.
    private static final String RUNTIME = "http://localhost:8489";

    @Autowired
    private UserService userService;

    @Autowired
    private CoreCaseDataApi coreCaseDataApi;

    @Autowired
    private SecuredDocumentManagementService documentManagementService;

    @Autowired
    private CaseCategoriesService caseCategoriesService;

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void solicitorStartsASpecClaimAgainstTheImportedDefinition() {
        String authorisation = userService.getAccessToken(SOLICITOR, PASSWORD);
        String userId = userService.getUserInfo(authorisation).getUid();

        // Runs CREATE_CLAIM_SPEC's about-to-start callback in this service.
        var start = coreCaseDataApi.startForCaseworker(
            authorisation, serviceToken(), userId, "CIVIL", "CIVIL", "CREATE_CLAIM_SPEC");

        assertThat(start.getToken()).isNotBlank();
        assertThat(start.getEventId()).isEqualTo("CREATE_CLAIM_SPEC");
    }

    @Test
    @SneakyThrows
    void importsTheGeneralApplicationCaseType() {
        String authorisation = userService.getAccessToken(SYSTEM_UPDATE, PASSWORD);

        HttpResponse<String> jurisdictions = client.send(
            HttpRequest.newBuilder(URI.create(
                    "http://localhost:4452/aggregated/caseworkers/:uid/jurisdictions?access=read"))
                .header("Content-Type", "application/json")
                .header("Authorization", authorisation)
                .header("ServiceAuthorization", serviceToken())
                .build(),
            HttpResponse.BodyHandlers.ofString());

        assertThat(jurisdictions.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(jurisdictions.body()).findValuesAsText("id"))
            .contains("CIVIL", "GENERALAPPLICATION");
    }

    @Test
    @SneakyThrows
    void deploysCivilsBusinessProcessesToCamunda() {
        for (String process : new String[] {"CREATE_CLAIM_PROCESS_ID_SPEC_AFTER_PAYMENT", "GA_INITIATE_PROCESS_ID"}) {
            HttpResponse<String> definition = client.send(
                HttpRequest.newBuilder(URI.create(
                    CivilCftlibConfig.CAMUNDA_URL + "/engine-rest/process-definition/key/" + process + "/tenant-id/civil"))
                    .build(),
                HttpResponse.BodyHandlers.ofString());

            assertThat(definition.statusCode()).as(process).isEqualTo(200);
        }
    }

    @Test
    void storesAndReturnsDocumentsThroughCaseDocumentAm() {
        String authorisation = userService.getAccessToken(SOLICITOR, PASSWORD);
        byte[] content = "%PDF-1.4 civil cftlib".getBytes(StandardCharsets.UTF_8);

        CaseDocument uploaded = documentManagementService.uploadDocument(
            authorisation, new PDF("cftlib-test.pdf", content, DocumentType.SEALED_CLAIM));
        byte[] downloaded = documentManagementService.downloadDocument(
            authorisation, uploaded.getDocumentLink().getDocumentUrl());

        assertThat(uploaded.getDocumentLink().getDocumentHash()).isNotBlank();
        assertThat(downloaded).isEqualTo(content);
    }

    @Test
    void signsTestsInThroughLoginUser() {
        JsonNode user = userInfo(SOLICITOR);

        assertThat(user.path("email").asText()).isEqualTo(SOLICITOR);
        assertThat(roles(user)).contains("caseworker-civil-solicitor");
    }

    /**
     * One user of each kind civil's tests sign in as, with an IDAM role and an organisational role that kind holds.
     */
    @Test
    @SneakyThrows
    void signsInEachKindOfCivilUserWithTheirRoles() {
        Map<String, List<String>> users = Map.of(
            "DJ.Amy.Powell@ejudiciary.net", List.of("caseworker-civil-judge", "judge"),
            "49932114EMP-@ejudiciary.net", List.of("caseworker-civil-judge", "fee-paid-judge"),
            "hearing_center_admin_reg1@justice.gov.uk", List.of("caseworker-civil-admin", "hearing-centre-admin"),
            "tribunal_legal_caseworker_reg1@justice.gov.uk", List.of("caseworker-civil", "tribunal-caseworker"),
            "ctsc_admin@justice.gov.uk", List.of("ctsc", "ctsc-team-leader"),
            "nbc_admin_region1@justice.gov.uk", List.of("caseworker-civil-admin", "national-business-centre"),
            "caseworkerwlutl@justice.gov.uk", List.of("caseworker-civil-admin", "wlu-team-leader"),
            // Stands in for the region 1 hearing centre admin.
            "civil-admin@mailnesia.com", List.of("caseworker-civil-admin", "hearing-centre-admin")
        );
        for (var user : users.entrySet()) {
            JsonNode details = userInfo(user.getKey());
            assertThat(roles(details)).as(user.getKey()).contains(user.getValue().get(0));
            assertThat(organisationalRoles(details.path("uid").asText())).as(user.getKey())
                .contains(user.getValue().get(1));
        }
        // ExUI puts a user holding a role naming "admin", "judge" or "ctsc" in that category, rather than legal
        // operations.
        assertThat(roles(userInfo("tribunal_legal_caseworker_reg1@justice.gov.uk")))
            .containsExactlyInAnyOrder("caseworker", "caseworker-civil");
        assertThat(roles(userInfo("civilmoneyclaimsdemo@gmail.com"))).containsExactly("citizen");
    }

    @Test
    @SneakyThrows
    void listsTheUsersOnTheLoginPageByKind() {
        HttpResponse<String> page = client.send(
            HttpRequest.newBuilder(URI.create(
                "http://localhost:5062/login?client_id=xuiwebapp&redirect_uri=http://localhost:3000/oauth2/callback"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
        assertThat(page.body()).contains("Judges", "Hearing centre admins", "Legal operations", "CTSC",
                                         "National Business Centre", "Welsh Language Unit", "Solicitors", "Citizens",
                                         "DJ.Amy.Powell@ejudiciary.net");
    }

    /**
     * The reference data ExUI's hearing journeys read, which {@link CivilReferenceData} gives cftlib's refData
     * stand-in, from civil-wiremock-mappings for the court venues and hearing channels, keyed as this service looks it
     * up.
     */
    @Test
    @SneakyThrows
    void servesTheReferenceDataExuisHearingJourneysRead() {
        JsonNode caseTypes = refData("/refdata/commondata/lov/categories/caseType?serviceId=AAA6&isChildRequired=Y");
        assertThat(caseTypes.findValuesAsText("key")).contains("AAA6-FAST_CLAIM");
        assertThat(refData("/refdata/commondata/lov/categories/HearingType?serviceId=AAA7").findValuesAsText("key"))
            .contains("AAA7-TRI");
        assertThat(refData("/refdata/commondata/lov/categories/HearingChannel?serviceId=AAA6").findValuesAsText("key"))
            .contains("INTER");
        for (String service : new String[] {"AAA6", "AAA7"}) {
            assertThat(refData("/refdata/commondata/caseflags/service-id=" + service).findValuesAsText("flagCode"))
                .contains("PF0002");
        }
        assertThat(refData("/refdata/location/court-venues?epimms_id=20262").findValuesAsText("court_name"))
            .containsExactly("Central London County Court");
        assertThat(refData("/refdata/location/court-venues/venue-search?search-string=central%20london")
                       .findValuesAsText("epimms_id")).contains("20262");

        HttpResponse<String> judges = client.send(
            HttpRequest.newBuilder(URI.create(RUNTIME + "/refdata/judicial/users/search"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"searchString\": \"powell\"}"))
                .build(),
            HttpResponse.BodyHandlers.ofString());
        // The judge a hearing names is one who can sign in.
        assertThat(mapper.readTree(judges.body()).findValuesAsText("idamId"))
            .containsExactly(userInfo("DJ.Amy.Powell@ejudiciary.net").path("uid").asText());
    }

    /**
     * A hearing request's case categories, which this service reads from the same lists of values ExUI's hearing
     * journeys do (RD_COMMONDATA_API_URL), for each kind of claim. HMC refuses a request without them.
     */
    @Test
    void findsTheCaseCategoriesOfAHearingRequest() {
        String authorisation = userService.getAccessToken(SYSTEM_UPDATE, PASSWORD);
        CaseData specified = CaseData.builder().caseAccessCategory(CaseCategory.SPEC_CLAIM)
            .responseClaimTrack("FAST_CLAIM").build();
        CaseData unspecified = CaseData.builder().caseAccessCategory(CaseCategory.UNSPEC_CLAIM)
            .allocatedTrack(AllocatedTrack.MULTI_CLAIM).build();

        assertThat(caseCategoriesService.getCaseCategoriesFor(CategoryType.CASE_TYPE, specified, authorisation))
            .extracting(CaseCategoryModel::getCategoryValue).isEqualTo("AAA6-FAST_CLAIM");
        assertThat(caseCategoriesService.getCaseCategoriesFor(CategoryType.CASE_SUBTYPE, specified, authorisation))
            .extracting(CaseCategoryModel::getCategoryValue, CaseCategoryModel::getCategoryParent)
            .containsExactly("AAA6-FAST_CLAIM", "AAA6-FAST_CLAIM");
        assertThat(caseCategoriesService.getCaseCategoriesFor(CategoryType.CASE_TYPE, unspecified, authorisation))
            .extracting(CaseCategoryModel::getCategoryValue).isEqualTo("AAA7-MULTI_CLAIM");
    }

    /**
     * ExUI shows the Hearings tab for the jurisdictions and case types its UI configuration lists. Its own list has
     * CIVIL only for the CIVIL case type, and {@link CivilCftlibBoot}'s hearings service adds every case type, so
     * general applications get the tab too, as AAT's configuration gives it them.
     */
    @Test
    @SneakyThrows
    void exuiShowsTheHearingsTabForEveryCivilCaseType() {
        // cftlibTest leaves ExUI off when cftlib runs its dependencies as processes, unless RSE_LIB_XUI chooses it.
        assumeFalse("off".equalsIgnoreCase(String.valueOf(System.getenv("RSE_LIB_XUI")).trim()), "ExUI is off");
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:3000/external/config/ui/")).build();
        HttpResponse<String> response = null;
        // ExUI may still be starting in its container.
        for (int attempt = 0; attempt < 90 && (response == null || response.statusCode() != 200); attempt++) {
            if (attempt > 0) {
                Thread.sleep(2000);
            }
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                response = null;
            }
        }
        assertThat(response).isNotNull();
        assertThat(response.statusCode()).isEqualTo(200);
        List<String> civilCaseTypes = new ArrayList<>();
        for (JsonNode variation : mapper.readTree(response.body())
            .at("/hearingJurisdictionConfig/hearingJurisdictions/.+")) {
            if ("CIVIL".equals(variation.path("jurisdiction").asText())) {
                variation.path("includeCaseTypes").forEach(caseType -> civilCaseTypes.add(caseType.asText()));
            }
        }
        assertThat(civilCaseTypes).contains("CIVIL", ".+");
    }

    @SneakyThrows
    private JsonNode refData(String path) {
        HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(RUNTIME + path)).build(),
                                                    HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return mapper.readTree(response.body());
    }

    @SneakyThrows
    private JsonNode userInfo(String email) {
        HttpResponse<String> login = client.send(
            HttpRequest.newBuilder(URI.create(RUNTIME + "/loginUser"
                                                  + "?username=" + URLEncoder.encode(email, StandardCharsets.UTF_8)
                                                  + "&password=" + PASSWORD))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).as(email).isEqualTo(200);
        HttpResponse<String> userInfo = client.send(
            HttpRequest.newBuilder(URI.create(RUNTIME + "/o/userinfo"))
                .header("Authorization", "Bearer " + mapper.readTree(login.body()).path("access_token").asText())
                .build(),
            HttpResponse.BodyHandlers.ofString());
        return mapper.readTree(userInfo.body());
    }

    private static List<String> roles(JsonNode userInfo) {
        List<String> roles = new ArrayList<>();
        userInfo.path("roles").forEach(role -> roles.add(role.asText()));
        return roles;
    }

    @SneakyThrows
    private List<String> organisationalRoles(String userId) {
        try (var connection = cftlib().getConnection(Database.AM)) {
            var query = connection.prepareStatement(
                "select role_name from role_assignment where actor_id = ? and role_type = 'ORGANISATION'");
            query.setString(1, userId);
            var results = query.executeQuery();
            List<String> roles = new ArrayList<>();
            while (results.next()) {
                roles.add(results.getString(1));
            }
            return roles;
        }
    }

    private String serviceToken() {
        return cftlib().generateDummyS2SToken("civil_service");
    }
}
