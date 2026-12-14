package uk.gov.hmcts.reform.civil.cftlib;

import uk.gov.hmcts.rse.ccd.lib.api.IdamUser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The users civil's tests sign in as, one of each kind of civil user, for the local stack's IDAM simulator. The login
 * page lists them by kind, and every one has the password 'password'.
 *
 * <p>They are the users of civil-ccd-definition's CodeceptJS and Playwright suites and of
 * bin/shared/add-org-roles-to-users.sh, which gives them their organisational roles in AAT and preview; locally
 * {@link OrganisationalRoles} reads the same script. Users the suites name that the script gives no roles take the
 * roles of the user in it they stand in for. Some users also hold roles no one in the script has.
 * CivilTestUsersTest, which check runs as cftlibUnitTest, checks this list against the script, so a change to the script that this
 * list doesn't follow fails the pull request that makes it.
 *
 * <p>In AAT their IDAM roles are set up by hand, so these are chosen to give each kind of user the access civil's
 * definitions grant it, and the role names ExUI reads a user's category from: judicial users hold a role naming
 * "judge", admin users one naming "admin", CTSC users "ctsc", and legal operations neither.
 */
final class CivilTestUsers {

    /**
     * A kind of civil user, under whose heading the login page lists them.
     */
    enum Kind {
        SOLICITOR("Solicitors", false),
        JUDGE("Judges", true),
        HEARING_CENTRE_ADMIN("Hearing centre admins", true),
        LEGAL_OPERATIONS("Legal operations", true),
        CTSC("CTSC", true),
        NATIONAL_BUSINESS_CENTRE("National Business Centre", true),
        WELSH_LANGUAGE_UNIT("Welsh Language Unit", true),
        CITIZEN("Citizens", false),
        SYSTEM("System and support", false);

        final String heading;
        // Whether each user of this kind holds organisational roles, as staff and judges do in AAT.
        final boolean organisational;

        Kind(String heading, boolean organisational) {
            this.heading = heading;
            this.organisational = organisational;
        }
    }

    /**
     * A test user, with the personal code a judge has in judicial reference data, by which a hearing request names
     * them.
     */
    record TestUser(Kind kind, IdamUser idam, String personalCode) {

        TestUser {
            if ((kind == Kind.JUDGE) != (personalCode != null)) {
                throw new IllegalArgumentException("Judges, and only judges, have a personal code: " + idam.email());
            }
        }

        String email() {
            return idam.email();
        }
    }

    private static final String[] SOLICITOR_ROLES = {
        "caseworker", "caseworker-civil", "caseworker-civil-solicitor", "pui-case-manager", "pui-organisation-manager",
        "pui-user-manager", "pui-finance-manager", "pui-caa", "payments"
    };
    private static final String[] JUDGE_ROLES = {"caseworker", "caseworker-civil", "caseworker-civil-judge"};
    private static final String[] ADMIN_ROLES = {"caseworker", "caseworker-civil", "caseworker-civil-admin"};
    private static final String[] LEGAL_OPS_ROLES = {"caseworker", "caseworker-civil"};
    private static final String[] CTSC_ROLES = {"caseworker", "caseworker-civil", "ctsc"};
    private static final String[] CITIZEN_ROLES = {"citizen"};

    static final String SYSTEM_UPDATE = "civil-system-update@mailnesia.com";

    private static final List<TestUser> USERS = List.of(
        // civil-ccd-definition playwright-e2e/config/users/exui-users.ts and e2e/config.js
        user(Kind.SOLICITOR, "Claimant", "Solicitor", "hmcts.civil+organisation.1.solicitor.1@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Claimant Solicitor", "Bulk Claims", "hmcts.civil+organisation.1.solicitor.2@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Claimant Organisation", "Superuser", "hmcts.civil+organisation.1.superuser@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Defendant Solicitor", "One", "hmcts.civil+organisation.2.solicitor.1@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Defendant One Organisation", "Superuser",
             "hmcts.civil+organisation.2.superuser@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Defendant Solicitor", "Two", "hmcts.civil+organisation.3.solicitor.1@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Defendant Two Organisation", "Superuser",
             "hmcts.civil+organisation.3.superuser@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Other Solicitor", "One", "civil.damages.claims+organisation.1.solicitor.1@gmail.com",
             SOLICITOR_ROLES),
        user(Kind.SOLICITOR, "Other Solicitor", "Two", "civil.damages.claims+organisation.2.solicitor.1@gmail.com",
             SOLICITOR_ROLES),

        // Each judge's personal code in the judicial reference data ExUI offers judges from. A judge whose email holds
        // a code has that one; the others have local codes.
        judge("Circuit Judge", "Region 1", "4917924EMP-@ejudiciary.net", "4917924"),
        judge("Amy", "Powell", "DJ.Amy.Powell@ejudiciary.net", "9000001"),
        judge("Circuit Judge", "Region 2", "EMP42506@ejudiciary.net", "42506"),
        judge("Judge", "Region 3", "4924221EMP-@ejudiciary.net", "4924221"),
        judge("Judge", "Region 4", "4924246EMP-@ejudiciary.net", "4924246"),
        judge("Second Judge", "Region 4", "4925359EMP-@ejudiciary.net", "4925359"),
        judge("Angel", "Morgan", "DJ.Angel.Morgan@ejudiciary.net", "9000006"),
        judge("Local", "Judge", "judge-civil-02@example.com", "9000007"),
        judge("Leadership", "Judge", "EMP47622@ejudiciary.net", "47622"),
        judge("Fee-paid", "Judge", "49932114EMP-@ejudiciary.net", "49932114"),
        // District judges, one per region, that bin/shared/add-org-roles-to-users.sh gives roles to.
        judge("District Judge", "Region 1", "judge_reg1@hmcts.net", "9000011"),
        judge("District Judge", "Region 2", "judge_reg2@hmcts.net", "9000012"),
        judge("District Judge", "Region 3", "judge_reg3@hmcts.net", "9000013"),
        judge("District Judge", "Region 4", "judge_reg4@hmcts.net", "9000014"),
        judge("District Judge", "Region 5", "judge_reg5@hmcts.net", "9000015"),
        judge("District Judge", "Region 6", "judge_reg6@hmcts.net", "9000016"),
        judge("District Judge", "Region 7", "judge_reg7@hmcts.net", "9000017"),

        user(Kind.HEARING_CENTRE_ADMIN, "Civil", "Admin", "civil-admin@mailnesia.com", ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 1", "hearing_center_admin_reg1@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 2", "hearing_center_admin_reg2@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 3", "hearing_center_admin_reg3@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 4", "hearing_center_admin_reg4@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 4 (CodeceptJS)",
             "hearing_center_admin_region4@justice.gov.uk", ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 5", "hearing_center_admin_reg5@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 6", "hearing_center_admin_reg6@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Hearing Centre Admin", "Region 7", "hearing_center_admin_reg7@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.HEARING_CENTRE_ADMIN, "Local Hearing Centre", "Admin", "hearing-centre-admin-01@example.com",
             ADMIN_ROLES),

        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 1", "tribunal_legal_caseworker_reg1@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 2", "tribunal_legal_caseworker_reg2@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 3", "tribunal_legal_caseworker_reg3@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 4", "tribunal_legal_caseworker_reg4@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 5", "tribunal_legal_caseworker_reg5@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 6", "tribunal_legal_caseworker_reg6@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "Region 7", "tribunal_legal_caseworker_reg7@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Legal Caseworker", "National",
             "tribunal_legal_caseworker_national@justice.gov.uk", LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "GA Legal Caseworker", "National",
             "ga_tribunal_legal_caseworker_national@justice.gov.uk", LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Senior Legal Caseworker", "Region 4", "seniorcivil_tbcw_region4@justice.gov.uk",
             LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Senior Tribunal Caseworker", "Region 4",
             "sr_tribunal_caseworker_region4@justice.gov.uk", LEGAL_OPS_ROLES),
        user(Kind.LEGAL_OPERATIONS, "Local Legal", "Caseworker", "tribunal-caseworker-01@example.com", LEGAL_OPS_ROLES),

        user(Kind.CTSC, "CTSC", "Admin", "ctsc_admin@justice.gov.uk", CTSC_ROLES),
        user(Kind.CTSC, "CTSC", "Team Leader", "ctsc_team_leader@justice.gov.uk", CTSC_ROLES),
        user(Kind.CTSC, "CTSC Team Leader", "Region 4", "ctsc_team_leader_region4@justice.gov.uk", CTSC_ROLES),
        user(Kind.CTSC, "GA CTSC Team Leader", "National", "ga_ctsc_team_leader_national@justice.gov.uk", CTSC_ROLES),

        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Admin", "Region 1", "nbc_admin_region1@justice.gov.uk", ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Admin", "Region 2", "nbc_admin_region2@justice.gov.uk", ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Admin and Team Leader", "Region 2", "nbc_admin_reg2@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Admin", "Region 4", "nbc_admin_region4@justice.gov.uk", ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Team Leader", "Region 1", "nbc_team_lead_reg1@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "NBC Team Leader", "Region 4", "nbc_team_leader_region4@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "GA NBC Admin", "National", "ga_nbc_admin_national@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "GA NBC Team Leader", "National",
             "ga_nbc_team_leader_national@justice.gov.uk", ADMIN_ROLES),
        user(Kind.NATIONAL_BUSINESS_CENTRE, "Local NBC", "Team Leader", "nbc-team-leader@mailnesia.com", ADMIN_ROLES),

        user(Kind.WELSH_LANGUAGE_UNIT, "WLU", "Caseworker", "casewrokerWLU@justice.gov.uk", ADMIN_ROLES),
        user(Kind.WELSH_LANGUAGE_UNIT, "WLU", "Translation Unit", "welsh_translation_unit@justice.gov.uk",
             ADMIN_ROLES),
        user(Kind.WELSH_LANGUAGE_UNIT, "WLU", "Team Leader", "caseworkerwlutl@justice.gov.uk", ADMIN_ROLES),

        // Citizens' journeys create their own users. These are the ones e2e/config.js names for local testing.
        user(Kind.CITIZEN, "Claimant", "Citizen", "civilmoneyclaimsdemo@gmail.com", CITIZEN_ROLES),
        user(Kind.CITIZEN, "Defendant", "Citizen", "civiluatdefendant@gmail.com", CITIZEN_ROLES),

        user(Kind.SYSTEM, "Civil", "System Update", SYSTEM_UPDATE,
             "caseworker", "caseworker-civil", "caseworker-civil-systemupdate", "caseworker-caa",
             "caseworker-approver", "next-hearing-date-admin", "prd-admin"),
        user(Kind.SYSTEM, "PRD", "Admin", "civil.prd.admin@example.com", "caseworker", "prd-admin"),
        user(Kind.SYSTEM, "Case Access", "Administrator",
             "caseworker-caa@mailnesia.com", "caseworker", "caseworker-caa")
    );

    /**
     * The users the suites name that the script gives no roles, and the user in the script each stands in for.
     */
    private static final Map<String, String> STAND_INS = Map.ofEntries(
        Map.entry("judge-civil-02@example.com", "DJ.Amy.Powell@ejudiciary.net"),
        Map.entry("4925359EMP-@ejudiciary.net", "4924246EMP-@ejudiciary.net"),
        // A circuit and leadership judge.
        Map.entry("EMP47622@ejudiciary.net", "4917924EMP-@ejudiciary.net"),
        Map.entry("civil-admin@mailnesia.com", "hearing_center_admin_reg1@justice.gov.uk"),
        Map.entry("hearing-centre-admin-01@example.com", "hearing_center_admin_reg1@justice.gov.uk"),
        Map.entry("hearing_center_admin_region4@justice.gov.uk", "hearing_center_admin_reg4@justice.gov.uk"),
        Map.entry("tribunal-caseworker-01@example.com", "tribunal_legal_caseworker_reg1@justice.gov.uk"),
        Map.entry("tribunal_legal_caseworker_national@justice.gov.uk",
                  "ga_tribunal_legal_caseworker_national@justice.gov.uk"),
        // Senior tribunal caseworkers, as the script's region 4 legal caseworker is.
        Map.entry("seniorcivil_tbcw_region4@justice.gov.uk", "tribunal_legal_caseworker_reg4@justice.gov.uk"),
        Map.entry("sr_tribunal_caseworker_region4@justice.gov.uk", "tribunal_legal_caseworker_reg4@justice.gov.uk"),
        // A CTSC team leader, as the script's CTSC admin is.
        Map.entry("ctsc_team_leader_region4@justice.gov.uk", "ctsc_admin@justice.gov.uk"),
        Map.entry("nbc_admin_region4@justice.gov.uk", "nbc_admin_region1@justice.gov.uk"),
        // NBC team leaders at region 1's location, as the script's is.
        Map.entry("nbc_team_lead_reg1@justice.gov.uk", "nbc_team_leader_region4@justice.gov.uk"),
        Map.entry("nbc-team-leader@mailnesia.com", "nbc_team_leader_region4@justice.gov.uk")
    );

    /**
     * Roles no user in the script has, which these users hold as well as any the script gives them.
     */
    private static final Map<String, List<Map<String, Object>>> OWN_ROLES = Map.of(
        // civil's definitions give fee-paid judges their own access; no other test user is one.
        "49932114EMP-@ejudiciary.net", List.of(
            organisational("hmcts-judiciary", "BASIC", "JUDICIAL", Map.of("primaryLocation", "20262")),
            organisational("fee-paid-judge", "STANDARD", "JUDICIAL", Map.of(
                "jurisdiction", "CIVIL", "primaryLocation", "20262",
                "workTypes", "hearing_work,decision_making_work,applications")),
            organisational("hearing-viewer", "STANDARD", "JUDICIAL", Map.of(
                "jurisdiction", "CIVIL", "primaryLocation", "20262"))
        ),
        // HMC checks its callers' hearing roles, which the system update user holds through organisational role
        // mapping in an environment.
        SYSTEM_UPDATE, List.of(
            organisational("hearing-manager", "STANDARD", "SYSTEM", Map.of("jurisdiction", "CIVIL")),
            organisational("hearing-viewer", "STANDARD", "SYSTEM", Map.of("jurisdiction", "CIVIL"))
        )
    );

    private CivilTestUsers() {
    }

    static List<TestUser> all() {
        return USERS;
    }

    /**
     * Each user's organisational roles: those the script gives them, or else those of the user they stand in for, and
     * their own. Users with none are left out.
     */
    static Map<String, List<Map<String, Object>>> organisationalRoles(
        Map<String, List<Map<String, Object>>> fromScript) {
        Map<String, List<Map<String, Object>>> roles = new LinkedHashMap<>();
        for (TestUser user : USERS) {
            List<Map<String, Object>> userRoles = new ArrayList<>(scriptRolesOf(user.email(), fromScript));
            userRoles.addAll(OWN_ROLES.getOrDefault(user.email(), List.of()));
            if (!userRoles.isEmpty()) {
                roles.put(user.email(), userRoles);
            }
        }
        return roles;
    }

    /**
     * Where this list and the script disagree: calls in the script that can't be read, users the script gives roles
     * to that aren't created here, stand-ins for users the script no longer names, and staff and judges who'd get no
     * organisational roles.
     */
    static List<String> differencesFrom(OrganisationalRoles.Assignments script) {
        Map<String, List<Map<String, Object>>> fromScript = script.byUser();
        Set<String> emails = USERS.stream().map(TestUser::email).collect(Collectors.toSet());
        List<String> differences = new ArrayList<>(script.unreadable());
        fromScript.keySet().stream().filter(email -> !emails.contains(email))
            .forEach(email -> differences.add("The script gives roles to " + email + ", who isn't a test user"));
        STAND_INS.forEach((standIn, user) -> {
            if (!fromScript.containsKey(user)) {
                differences.add(standIn + " stands in for " + user + ", whom the script gives no roles");
            }
        });
        Map<String, List<Map<String, Object>>> roles = organisationalRoles(fromScript);
        USERS.stream()
            .filter(user -> user.kind().organisational && !roles.containsKey(user.email()))
            .forEach(user -> differences.add(user.email() + " would have no organisational roles"));
        return differences;
    }

    private static List<Map<String, Object>> scriptRolesOf(String email,
                                                           Map<String, List<Map<String, Object>>> fromScript) {
        return Stream.of(email, STAND_INS.get(email))
            .filter(Objects::nonNull)
            .map(fromScript::get)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(List.of());
    }

    private static Map<String, Object> organisational(String roleName, String grantType, String roleCategory,
                                                      Map<String, String> attributes) {
        return Map.of(
            "roleType", "ORGANISATION",
            "roleName", roleName,
            "classification", "PUBLIC",
            "grantType", grantType,
            "roleCategory", roleCategory,
            "readOnly", false,
            "attributes", attributes,
            "authorisations", List.of()
        );
    }

    private static TestUser user(Kind kind, String forename, String surname, String email, String... roles) {
        return new TestUser(kind, IdamUser.quickLogin(kind.heading, forename, surname, email, roles), null);
    }

    private static TestUser judge(String forename, String surname, String email, String personalCode) {
        return new TestUser(Kind.JUDGE, IdamUser.quickLogin(Kind.JUDGE.heading, forename, surname, email, JUDGE_ROLES),
                            personalCode);
    }
}
