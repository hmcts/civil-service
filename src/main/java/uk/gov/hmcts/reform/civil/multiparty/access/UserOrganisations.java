package uk.gov.hmcts.reform.civil.multiparty.access;

import java.util.Optional;

/**
 * Where a professional user's organisation comes from, when something other than PRD should answer. cftlib's PRD
 * stand-in (wiremock) gives every user the same organisation, so the local stack provides its own answer for the
 * PoC's firms; in an environment there is no such bean and PRD answers.
 */
public interface UserOrganisations {

    /** The PRD organisation id for this user, if this source knows them. */
    Optional<String> organisationOf(String userId, String email);
}
