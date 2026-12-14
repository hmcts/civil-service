package uk.gov.hmcts.reform.civil.multiparty.access;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.reform.civil.prd.model.Organisation;
import uk.gov.hmcts.reform.civil.service.OrganisationService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.Optional;
import java.util.Set;

/**
 * Works out who is asking. Data-store forwards the user's own token on every call to {@code /ccd-persistence}, including
 * case loads, so the case view can ask IDAM for the user's id and roles and PRD for their organisation.
 */
@Component
@RequiredArgsConstructor
public class CaseUserResolver {

    private final UserService userService;
    private final OrganisationService organisationService;

    public Optional<CaseUser> current() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return Optional.empty();
        }
        HttpServletRequest request = attributes.getRequest();
        String token = request.getHeader(HttpHeaders.AUTHORIZATION);
        return token == null ? Optional.empty() : Optional.of(fromToken(token));
    }

    /**
     * The user behind a case <em>read</em> only. The runtime also loads the case view while it writes an event's
     * {@code case_event} snapshot (a POST), and that snapshot is shown in case history to everyone, so a per-user view
     * must never be built for it.
     */
    public Optional<CaseUser> currentReader() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
            && "GET".equals(attributes.getRequest().getMethod())) {
            return current();
        }
        return Optional.empty();
    }

    public CaseUser fromToken(String bearerToken) {
        UserInfo info = userService.getUserInfo(bearerToken);
        Set<String> roles = info.getRoles() == null ? Set.of() : Set.copyOf(info.getRoles());
        CaseUser withoutOrganisation = new CaseUser(info.getUid(), roles, null);
        if (withoutOrganisation.isCitizen() || withoutOrganisation.isInternal()) {
            return withoutOrganisation;
        }
        String organisationId = organisationService.findOrganisation(bearerToken)
            .map(Organisation::getOrganisationIdentifier)
            .orElse(null);
        return new CaseUser(info.getUid(), roles, organisationId);
    }
}
