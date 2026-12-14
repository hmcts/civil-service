package uk.gov.hmcts.reform.civil.multiparty.access;

import java.util.Set;

/**
 * Who is asking, as the access policy needs to know it: the IDAM user id and roles from the validated token, and the
 * PRD organisation the user belongs to (null for citizens and staff).
 */
public record CaseUser(String userId, Set<String> roles, String organisationId) {

    /**
     * Staff and judicial roles. They see the whole case; see {@link CaseAccessPolicy} for what they may do.
     */
    static final Set<String> INTERNAL_ROLES = Set.of(
        "caseworker-civil-admin", "caseworker-civil-staff", "caseworker-civil-judge", "judge", "legal-adviser",
        "hearing-centre-admin", "hearing-centre-team-leader", "ctsc", "ctsc-team-leader",
        "caseworker-civil-systemupdate");

    /** Roles that may act for parties on the case's behalf, for example to record a response received on paper. */
    static final Set<String> STAFF_ROLES = Set.of(
        "caseworker-civil-admin", "caseworker-civil-staff", "hearing-centre-admin", "hearing-centre-team-leader",
        "ctsc", "ctsc-team-leader", "caseworker-civil-systemupdate");

    public static CaseUser citizen(String userId) {
        return new CaseUser(userId, Set.of("citizen"), null);
    }

    public static CaseUser solicitor(String userId, String organisationId) {
        return new CaseUser(userId, Set.of("caseworker-civil", "caseworker-civil-solicitor"), organisationId);
    }

    public static CaseUser staff(String userId) {
        return new CaseUser(userId, Set.of("caseworker-civil", "caseworker-civil-staff"), null);
    }

    public static CaseUser judge(String userId) {
        return new CaseUser(userId, Set.of("caseworker-civil", "caseworker-civil-judge", "judge"), null);
    }

    public boolean isInternal() {
        return roles.stream().anyMatch(INTERNAL_ROLES::contains);
    }

    public boolean isStaff() {
        return roles.stream().anyMatch(STAFF_ROLES::contains);
    }

    public boolean isCitizen() {
        return roles.contains("citizen");
    }
}
