package uk.gov.hmcts.reform.civil.cftlib;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The local stack's test users ({@link CivilTestUsers}) against bin/shared/add-org-roles-to-users.sh, which gives them
 * their organisational roles in AAT and preview. A change to the script that the users don't follow fails here,
 * rather than in the local stack after it merges.
 */
class CivilTestUsersTest {

    private static final Path SCRIPT = Path.of("bin/shared/add-org-roles-to-users.sh");

    @Test
    void createsEveryUserTheScriptGivesRolesToAndGivesEveryStaffUserAndJudgeRoles() {
        var script = OrganisationalRoles.fromScript(SCRIPT);

        assertThat(script.byUser()).isNotEmpty();
        assertThat(CivilTestUsers.differencesFrom(script))
            .as("Add users the script names to CivilTestUsers, with their kind, or change their stand-ins")
            .isEmpty();
    }

    @Test
    void givesTheSystemUpdateUserItsHearingRoles() {
        var roles = CivilTestUsers.organisationalRoles(OrganisationalRoles.fromScript(SCRIPT).byUser());

        assertThat(roles.get(CivilTestUsers.SYSTEM_UPDATE)).extracting(role -> role.get("roleName"))
            .contains("hearing-manager", "hearing-viewer");
    }

    @Test
    void readsCallsAsBashWould() {
        var script = OrganisationalRoles.parse(List.of(
            "# ${dir}/organisational-role-assignment.sh \"commented@example.com\" \"p\" \"PUBLIC\" \"judge\" '{}' "
                + "\"JUDICIAL\"",
            "\"${dir}/organisational-role-assignment.sh\" \"quoted@example.com\" \"${PWD}\" \"PUBLIC\" "
                + "\"hmcts-judiciary\" '{\"primaryLocation\":\"1\"}' \"JUDICIAL\" '[\"373\"]' || true # a comment",
            "${dir}/organisational-role-assignment.sh \\",
            "  \"continued@example.com\" \"p\" \\",
            "  \"RESTRICTED\" \"judge\" '{\"jurisdiction\":\"CIVIL\"}' \"JUDICIAL\"",
            "bash ./organisational-role-assignment.sh defaulted@example.com p",
            "echo \"organisational-role-assignment.sh is not called here\""
        ));

        assertThat(script.unreadable()).isEmpty();
        assertThat(script.byUser()).containsOnlyKeys(
            "quoted@example.com", "continued@example.com", "defaulted@example.com");
        assertThat(script.byUser().get("quoted@example.com")).containsExactly(Map.of(
            "roleType", "ORGANISATION",
            "roleName", "hmcts-judiciary",
            "classification", "PUBLIC",
            "grantType", "BASIC",
            "roleCategory", "JUDICIAL",
            "readOnly", false,
            "attributes", Map.of("primaryLocation", "1"),
            "authorisations", List.of("373")
        ));
        assertThat(script.byUser().get("continued@example.com").get(0))
            .containsEntry("classification", "RESTRICTED")
            .containsEntry("roleName", "judge");
        // The assignment script's defaults.
        assertThat(script.byUser().get("defaulted@example.com").get(0))
            .containsEntry("classification", "PUBLIC")
            .containsEntry("roleName", "tribunal-caseworker")
            .containsEntry("roleCategory", "LEGAL_OPERATIONS")
            .containsEntry("attributes", Map.of("jurisdiction", "CIVIL"))
            .containsEntry("authorisations", List.of());
    }

    @Test
    void reportsACallItCannotRead() {
        var script = OrganisationalRoles.parse(List.of(
            "${dir}/organisational-role-assignment.sh \"${EMAIL}\" \"p\" \"PUBLIC\" \"judge\" '{}' \"JUDICIAL\"",
            "${dir}/organisational-role-assignment.sh \"bad@example.com\" \"p\" \"PUBLIC\" \"judge\" '{' \"JUDICIAL\""
        ));

        assertThat(script.byUser()).isEmpty();
        assertThat(script.unreadable()).hasSize(2);
        assertThat(CivilTestUsers.differencesFrom(script)).containsAll(script.unreadable());
    }

    @Test
    void reportsACallThatDoesNotStartItsCommand() {
        var script = OrganisationalRoles.parse(List.of(
            "for r in 1 2 3; do ${dir}/organisational-role-assignment.sh \"judge_reg${r}@hmcts.net\" \"p\" "
                + "\"PUBLIC\" \"judge\" '{}' \"JUDICIAL\"; done",
            "if true; then exec ./organisational-role-assignment.sh then@example.com p; fi"
        ));

        assertThat(script.byUser()).isEmpty();
        assertThat(script.unreadable()).hasSize(2)
            .allMatch(difference -> difference.startsWith(
                "Names organisational-role-assignment.sh but doesn't start with it: "));
    }

    @Test
    void reportsAStandInForAUserTheScriptNoLongerNames() {
        var roles = OrganisationalRoles.fromScript(SCRIPT).byUser();
        roles.remove("nbc_team_leader_region4@justice.gov.uk");

        assertThat(CivilTestUsers.differencesFrom(new OrganisationalRoles.Assignments(roles, List.of())))
            .contains("nbc-team-leader@mailnesia.com stands in for nbc_team_leader_region4@justice.gov.uk, "
                          + "whom the script gives no roles")
            .contains("nbc-team-leader@mailnesia.com would have no organisational roles");
    }

    @Test
    void reportsAUserTheScriptNamesWhoIsNotCreated() {
        var roles = new LinkedHashMap<>(OrganisationalRoles.fromScript(SCRIPT).byUser());
        roles.put("new_user@justice.gov.uk", List.of());

        assertThat(CivilTestUsers.differencesFrom(new OrganisationalRoles.Assignments(roles, List.of())))
            .containsExactly("The script gives roles to new_user@justice.gov.uk, who isn't a test user");
    }
}
