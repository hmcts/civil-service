package uk.gov.hmcts.reform.civil.multiparty.access;

/**
 * Who is asking. The service works this out from the token; nothing about a party or a claim comes from CCD roles.
 *
 * @param organisationId the organisation a professional user belongs to, if any
 * @param court a judge or member of court staff, who sees and manages every claim on a case
 * @param system the service acting on its own behalf, for scheduled and follow-on work
 */
public record CaseUser(String idamId, String organisationId, boolean court, boolean system) {

    public static CaseUser person(String idamId) {
        return new CaseUser(idamId, null, false, false);
    }

    public static CaseUser professional(String idamId, String organisationId) {
        return new CaseUser(idamId, organisationId, false, false);
    }

    public static CaseUser courtUser(String idamId) {
        return new CaseUser(idamId, null, true, false);
    }

    public static CaseUser systemUser() {
        return new CaseUser(null, null, false, true);
    }
}
