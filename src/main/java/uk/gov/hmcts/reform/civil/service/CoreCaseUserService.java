package uk.gov.hmcts.reform.civil.service;

import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.Recover;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.authorisation.generators.AuthTokenGenerator;
import uk.gov.hmcts.reform.ccd.client.CaseAccessDataStoreApi;
import uk.gov.hmcts.reform.ccd.client.CaseAssignmentApi;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRole;
import uk.gov.hmcts.reform.ccd.client.model.CaseAssignmentUserRolesResource;
import uk.gov.hmcts.reform.ccd.model.AddCaseAssignedUserRolesRequest;
import uk.gov.hmcts.reform.ccd.model.CaseAssignedUserRole;
import uk.gov.hmcts.reform.ccd.model.CaseAssignedUserRoleWithOrganisation;
import uk.gov.hmcts.reform.ccd.model.CaseAssignedUserRolesRequest;
import uk.gov.hmcts.reform.ccd.model.CaseAssignedUserRolesResource;
import uk.gov.hmcts.reform.civil.config.CrossAccessUserConfiguration;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.exceptions.RetryableCaseUserException;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CoreCaseUserService {

    Logger log = LoggerFactory.getLogger(CoreCaseUserService.class);

    private final CaseAccessDataStoreApi caseAccessDataStoreApi;
    private final CaseAssignmentApi caseAssignmentApi;
    private final UserService userService;
    private final CrossAccessUserConfiguration crossAccessUserConfiguration;
    private final AuthTokenGenerator authTokenGenerator;

    @Retryable(retryFor = RetryableCaseUserException.class, backoff = @Backoff(delay = 500))
    public List<String> getUserCaseRoles(String caseId, String userId) {
        try {
            return caseAccessDataStoreApi.getUserRoles(
                    getCaaAccessToken(),
                    authTokenGenerator.generate(),
                    List.of(caseId)
                )
                .getCaseAssignedUserRoles().stream()
                .filter(c -> c.getUserId().equals(userId)).distinct()
                .map(CaseAssignedUserRole::getCaseRole).toList();
        } catch (FeignException.GatewayTimeout | FeignException.BadGateway | FeignException.ServiceUnavailable e) {
            log.error("Retryable FeignException caseId: {} userId: {}", caseId, userId);
            throw new RetryableCaseUserException(e.getMessage(), e);
        } catch (FeignException.NotFound ex) {
            log.error("User roles not found for caseId: {} userId: {}", caseId, userId, ex);
            return Collections.emptyList();
        } catch (Exception ex) {
            log.error("[CoreCaseUserService] Unexpected error occurred for caseId: {} userId: {}", caseId, userId, ex);
            return Collections.emptyList();
        }
    }

    @Recover
    public List<String> recover(RetryableCaseUserException ex) {
        log.error("[CoreCaseUserService] Retryable User Case Roles lookup failed after retries", ex);
        return Collections.emptyList();
    }

    public void assignCase(String caseId, String userId, String organisationId, CaseRole caseRole) {
        String caaAccessToken = getCaaAccessToken();

        if (!userWithCaseRoleExistsOnCase(caseId, caaAccessToken, caseRole, userId)) {
            assignUserToCaseForRole(caseId, userId, organisationId, caseRole, caaAccessToken);
        } else {
            log.info("Case already have the user with {} role", caseRole.getFormattedName());
        }
    }

    public void unassignCase(String caseId, String userId, String organisationId, CaseRole caseRole) {
        String caaAccessToken = getCaaAccessToken();
        if (userWithCaseRoleExistsOnCase(caseId, caaAccessToken, caseRole, userId)) {
            CaseAssignedUserRoleWithOrganisation caseAssignedUserRoleWithOrganisation = new CaseAssignedUserRoleWithOrganisation()
                .setCaseDataId(caseId)
                .setUserId(userId)
                .setCaseRole(caseRole.getFormattedName())
                .setOrganisationId(organisationId);
            removeAccessFromRole(caseAssignedUserRoleWithOrganisation, caaAccessToken);
        }
    }

    public void removeCreatorRoleCaseAssignment(String caseId, String userId, String organisationId) {

        String caaAccessToken = getCaaAccessToken();

        if (userWithCaseRoleExistsOnCase(caseId, caaAccessToken, CaseRole.CREATOR, userId)) {
            removeCreatorAccess(caseId, userId, organisationId, caaAccessToken);
        } else {
            log.info("User doesn't have {} role", CaseRole.CREATOR.getFormattedName());
        }
    }

    public boolean userHasCaseRole(String caseId, String userId, CaseRole caseRole) {
        return getUserCaseRoles(caseId, userId).stream()
            .anyMatch(c -> c.equals(caseRole.getFormattedName()));
    }

    public CaseAssignmentUserRolesResource getUserRoles(String caseId) {
        return caseAssignmentApi.getUserRoles(
            getCaaAccessToken(),
            authTokenGenerator.generate(),
            List.of(caseId)
        );
    }

    /**
     * Returns the ids of every user who holds any of the given case roles on the case.
     */
    public List<String> getUserIdsWithCaseRoles(String caseId, CaseRole... caseRoles) {
        List<String> roleNames = Arrays.stream(caseRoles).map(CaseRole::getFormattedName).toList();
        return Optional.ofNullable(getUserRoles(caseId))
            .map(CaseAssignmentUserRolesResource::getCaseAssignmentUserRoles)
            .orElse(Collections.emptyList())
            .stream()
            .filter(assignment -> roleNames.contains(assignment.getCaseRole()))
            .map(CaseAssignmentUserRole::getUserId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    }

    private String getCaaAccessToken() {
        return userService.getAccessToken(
            crossAccessUserConfiguration.getUserName(),
            crossAccessUserConfiguration.getPassword()
        );
    }

    private void assignUserToCaseForRole(String caseId, String userId, String organisationId,
                                         CaseRole caseRole, String caaAccessToken) {
        CaseAssignedUserRoleWithOrganisation caseAssignedUserRoleWithOrganisation
            = new CaseAssignedUserRoleWithOrganisation()
            .setCaseDataId(caseId)
            .setUserId(userId)
            .setCaseRole(caseRole.getFormattedName())
            .setOrganisationId(organisationId);

        caseAccessDataStoreApi.addCaseUserRoles(
            caaAccessToken,
            authTokenGenerator.generate(),
            new AddCaseAssignedUserRolesRequest()
                .setCaseAssignedUserRoles(List.of(caseAssignedUserRoleWithOrganisation))
        );
    }

    private void removeCreatorAccess(String caseId, String userId, String organisationId, String caaAccessToken) {
        CaseAssignedUserRoleWithOrganisation caseAssignedUserRoleWithOrganisation
            = new CaseAssignedUserRoleWithOrganisation()
            .setCaseDataId(caseId)
            .setUserId(userId)
            .setCaseRole(CaseRole.CREATOR.getFormattedName())
            .setOrganisationId(organisationId);

        removeAccessFromRole(caseAssignedUserRoleWithOrganisation, caaAccessToken);
    }

    private void removeAccessFromRole(CaseAssignedUserRoleWithOrganisation caseAssignedUserRoleWithOrganisation, String caaAccessToken) {
        caseAccessDataStoreApi.removeCaseUserRoles(
            caaAccessToken,
            authTokenGenerator.generate(),
            new CaseAssignedUserRolesRequest()
                .setCaseAssignedUserRoles(List.of(caseAssignedUserRoleWithOrganisation))
        );
    }

    private boolean userWithCaseRoleExistsOnCase(String caseId, String accessToken, CaseRole caseRole, String userId) {
        CaseAssignedUserRolesResource userRoles = caseAccessDataStoreApi.getUserRoles(
            accessToken,
            authTokenGenerator.generate(),
            List.of(caseId)
        );

        return userRoles.getCaseAssignedUserRoles().stream()
            .anyMatch(c ->
                          caseRole.getFormattedName().equals(c.getCaseRole())
                              && userId.equals(c.getUserId())
            );
    }
}
