package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.setup.CamundaDefinitionImporter;
import uk.gov.hmcts.reform.civil.setup.CamundaImportConfiguration;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLib;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLibConfigurer;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Seeds the local CCD stack for civil: roles, a login for each kind of civil user ({@link CivilTestUsers}) with the
 * organisational roles they hold in AAT, the reference data ExUI's hearing journeys read ({@link CivilReferenceData}),
 * the CIVIL and GENERALAPPLICATION definitions, and civil's business processes and work allocation DMNs in the cftlib
 * Camunda engine. {@link CivilCftlibBoot} declares civil's hearings before cftlib starts.
 */
@Slf4j
@Component
public class CivilCftlibConfig implements CFTLibConfigurer {

    static final String SERVICE_URL = "http://localhost:" + CivilCftlibBoot.PORT;
    static final String CAMUNDA_URL = "http://localhost:8999";

    // Roles the definitions grant access to, as HighLevelDataSetupApp adds them in preview and AAT, plus the
    // IDAM roles professional users hold.
    private static final String[] ROLES = {
        "caseworker-civil",
        "caseworker-approver",
        "prd-admin",
        "caseworker-civil-admin",
        "caseworker-civil-solicitor",
        "caseworker-civil-judge",
        "caseworker-civil-staff",
        "caseworker-civil-systemupdate",
        "caseworker-caa",
        "judge-profile",
        "basic-access",
        "ga-basic-access",
        "GS_profile",
        "legal-adviser",
        "caseworker-ras-validation",
        "admin-access",
        "full-access",
        "hearing-schedule-access",
        "civil-administrator-standard",
        "civil-administrator-basic",
        "civil-administrator-judge",
        "APP-SOL-UNSPEC-PROFILE",
        "APP-SOL-SPEC-PROFILE",
        "RES-SOL-ONE-UNSPEC-PROFILE",
        "RES-SOL-ONE-SPEC-PROFILE",
        "RES-SOL-TWO-UNSPEC-PROFILE",
        "RES-SOL-TWO-SPEC-PROFILE",
        "payment-access",
        "caseflags-admin",
        "caseflags-viewer",
        "caseworker-wa-task-configuration",
        "CITIZEN-CLAIMANT-PROFILE",
        "CITIZEN-DEFENDANT-PROFILE",
        "cui-admin-profile",
        "cui-nbc-profile",
        "citizen-profile",
        "citizen",
        "caseworker-civil-citizen-ui-pcqextractor",
        "judge",
        "hearing-centre-admin",
        "national-business-centre",
        "hearing-centre-team-leader",
        "next-hearing-date-admin",
        "court-officer-order",
        "APPLICANT-PROFILE-SPEC",
        "RESPONDENT-ONE-PROFILE-SPEC",
        "nbc-team-leader",
        "ctsc",
        "ctsc-team-leader",
        "caseworker-civil-doc-removal",
        "caseworker-civil-system-field-reader",
        "caseworker-civil-rparobot",
        "wlu-admin",
        "caseworker",
        "pui-case-manager",
        "pui-organisation-manager",
        "pui-user-manager",
        "pui-finance-manager",
        "pui-caa",
        "payments"
    };

    @Override
    public void configure(CFTLib lib) throws Exception {
        lib.createRoles(ROLES);
        Map<String, String> ids = new LinkedHashMap<>();
        for (CivilTestUsers.TestUser user : CivilTestUsers.all()) {
            String id = lib.createIdamUser(user.idam());
            if (id != null) {
                ids.put(user.email(), id);
            }
            if (user.kind() != CivilTestUsers.Kind.CITIZEN) {
                lib.createProfile(user.email(), "CIVIL", "CIVIL", "CASE_ISSUED");
            }
        }
        if (ids.isEmpty()) {
            // A real IDAM, in which these users and their roles are set up as AAT's are.
            log.warn("The stack signs in through a real IDAM, so civil's test users aren't given roles locally");
        } else {
            // The judges ExUI's hearing journeys offer, from cftlib's stand-in for judicial reference data.
            CivilTestUsers.all().stream()
                .filter(user -> user.personalCode() != null)
                .forEach(user -> lib.createJudicialUser(user.email(), user.personalCode()));
            grantOrganisationalRoles(lib, ids);
        }
        // The rest of the reference data ExUI's hearing journeys read.
        CivilReferenceData.load(lib);

        File definitions = new File(requiredEnv("CIVIL_CFTLIB_CCD_DEFINITIONS_DIR"));
        // ccd-definition-processor's template, as preview's xlsx build uses: it decides the columns each sheet keeps.
        File template = new File(requiredEnv("CIVIL_CFTLIB_CCD_TEMPLATE"));
        Map<String, String> substitutions = Map.of("CCD_DEF_CASE_SERVICE_BASE_URL", SERVICE_URL);
        for (String caseType : List.of("civil", "generalapplication")) {
            // The variants preview excludes: production-only sheets and the shuttered authorisations.
            lib.importJsonDefinition(new File(definitions, caseType), template, substitutions,
                "*-prod.json", "AuthorisationCaseType-shuttered.json");
        }

        deployBusinessProcesses();
        deployWorkAllocation(lib);
        // What the browser tests' workflow waits for before it starts them. Printed, as cftlib's own progress is,
        // because the console's log level hides this class's info messages.
        System.out.println("**** Civil's local stack is ready ****");
    }

    /**
     * The organisational roles civil's staff and judicial test users hold in AAT, which work allocation and hearings
     * read. Organisational role mapping gives them in an environment. Each boot replaces them, keeping the case roles
     * users have gained. Where the script and {@link CivilTestUsers} have drifted apart, the users still sign in, and
     * CivilTestUsersTest fails the change that caused it.
     */
    private void grantOrganisationalRoles(CFTLib lib, Map<String, String> ids) {
        var script = OrganisationalRoles.fromScript(Path.of(requiredEnv("CIVIL_CFTLIB_ORG_ROLES_SCRIPT")));
        CivilTestUsers.differencesFrom(script).forEach(difference -> log.warn(
            "bin/shared/add-org-roles-to-users.sh and CivilTestUsers differ: {}", difference));
        Map<String, List<Map<String, Object>>> roles = CivilTestUsers.organisationalRoles(script.byUser());
        lib.configureRoleAssignments(toJson(roles.entrySet().stream()
            .map(entry -> Map.of(
                "id", ids.get(entry.getKey()),
                "replaceOrganisationRoles", true,
                "roleAssignments", entry.getValue()
            ))
            .toList()));
        log.info("Gave {} test users their organisational roles", roles.size());
    }

    static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " isn't set. bootWithCCD and cftlibTest set it in build.gradle.");
        }
        return value;
    }

    /**
     * civil-wa-task-configuration's DMNs, which decide the tasks civil's case events create, for cftlib's wa feature.
     */
    private void deployWorkAllocation(CFTLib lib) {
        File dir = new File(requiredEnv("CIVIL_CFTLIB_WA_DMNS_DIR"));
        File[] dmns = dir.listFiles((parent, name) -> name.endsWith(".dmn"));
        if (dmns == null || dmns.length == 0) {
            throw new IllegalStateException("No WA DMNs in " + dir);
        }
        lib.importCamundaDefinitions("civil", dmns);
    }

    private static String toJson(Object value) {
        try {
            return new ObjectMapper().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private void deployBusinessProcesses() throws Exception {
        awaitCamunda();
        var configuration = CamundaImportConfiguration.fromEnvironment(
            Map.of(
                "CAMUNDA_BASE_URL", CAMUNDA_URL,
                "S2S_URL_BASE", "http://localhost:" + System.getenv().getOrDefault("RSE_LIB_S2S_PORT", "8489"),
                "S2S_SECRET", "AABBCCDDEEFFGGHH"
            ),
            Path.of(requiredEnv("CIVIL_CFTLIB_CAMUNDA_DIR"))
        );
        new CamundaDefinitionImporter(configuration).importDefinitions();
    }

    private static void awaitCamunda() throws InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(URI.create(CAMUNDA_URL + "/engine-rest/engine")).build();
        Instant deadline = Instant.now().plus(Duration.ofMinutes(5));
        while (Instant.now().isBefore(deadline)) {
            try {
                if (client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) {
                    return;
                }
            } catch (java.io.IOException e) {
                log.info("Waiting for Camunda at {}", CAMUNDA_URL);
            }
            Thread.sleep(2000);
        }
        throw new IllegalStateException("Camunda did not start at " + CAMUNDA_URL);
    }
}
