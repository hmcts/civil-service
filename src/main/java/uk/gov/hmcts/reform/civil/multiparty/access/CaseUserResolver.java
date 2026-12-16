package uk.gov.hmcts.reform.civil.multiparty.access;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.service.OrganisationService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.List;
import java.util.Set;

/**
 * Works out who is asking from their token: their IDAM id, their organisation if they are a professional user, and
 * whether they are a judge or court staff.
 */
@Service
@RequiredArgsConstructor
public class CaseUserResolver {

    private static final Set<String> COURT_ROLES = Set.of(
        "caseworker-civil-admin", "caseworker-civil-staff", "judge", "caseworker-civil-judge",
        "caseworker-civil-systemupdate");
    private static final String SOLICITOR_ROLE = "caseworker-civil-solicitor";

    private final UserService userService;
    private final OrganisationService organisationService;

    public CaseUser resolve(String authorisation) {
        UserInfo info = userService.getUserInfo(authorisation);
        List<String> roles = info.getRoles() == null ? List.of() : info.getRoles();
        if (roles.stream().anyMatch(COURT_ROLES::contains)) {
            return CaseUser.courtUser(info.getUid());
        }
        if (roles.contains(SOLICITOR_ROLE)) {
            String organisationId = organisationService.findOrganisation(authorisation)
                .map(o -> o.getOrganisationIdentifier())
                .orElse(null);
            return CaseUser.professional(info.getUid(), organisationId);
        }
        return CaseUser.person(info.getUid());
    }
}
