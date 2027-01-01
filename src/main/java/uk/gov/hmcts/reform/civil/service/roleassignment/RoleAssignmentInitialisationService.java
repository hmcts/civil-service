package uk.gov.hmcts.reform.civil.service.roleassignment;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.ras.model.GrantType;
import uk.gov.hmcts.reform.civil.ras.model.RoleAssignment;
import uk.gov.hmcts.reform.civil.ras.model.RoleAssignmentRequest;
import uk.gov.hmcts.reform.civil.ras.model.RoleCategory;
import uk.gov.hmcts.reform.civil.ras.model.RoleRequest;
import uk.gov.hmcts.reform.civil.ras.model.RoleType;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.RoleAssignmentsService;
import uk.gov.hmcts.reform.civil.service.UserService;

import jakarta.annotation.PostConstruct;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@Slf4j
@Component
@RequiredArgsConstructor(onConstructor = @__(@Autowired))
@ConditionalOnProperty(value = "role-initialisation.enabled", havingValue = "true")
public class RoleAssignmentInitialisationService {

    private static final String HEARINGS_SYSTEM_USER_REFERENCE = "civil-hearings-system-user";
    private static final String CASE_ALLOCATOR_SYSTEM_USER_REFERENCE = "civil-case-allocator-system-user";
    private static final String SYSTEM_USER_PROCESS = "civil-system-user";
    private static final String CIVIL = "CIVIL";
    private static final String GENERAL_APPLICATION = "GENERALAPPLICATION";

    private final SystemUpdateUserConfiguration systemUserConfig;
    private final RoleAssignmentsService roleAssignmentService;
    private final UserService userService;
    private final FeatureToggleService featureToggleService;

    @PostConstruct
    public void initialiseUserRolesOnStartUp() {
        try {
            assignHearingRoles(getSystemUserToken());
        } catch (Exception e) {
            log.error("Could not automatically create user role assignment", e);
        }

        try {
            assignCaseAllocatorToSystemUser(getSystemUserToken());
        } catch (Exception e) {
            log.error("Could not automatically create case allocator role assignment", e);
        }
    }

    private void assignHearingRoles(String userAuth) {
        log.info("Attempting to assign hearing roles");
        String userId = userService.getUserInfo(userAuth).getUid();
        RoleRequest roleRequest = new RoleRequest()
            .setAssignerId(userId)
            .setReference(HEARINGS_SYSTEM_USER_REFERENCE)
            .setProcess(SYSTEM_USER_PROCESS)
            .setReplaceExisting(true);

        RoleAssignmentRequest request = new RoleAssignmentRequest()
            .setRoleRequest(roleRequest)
            .setRequestedRoles(createHearingSystemRoles(userId, "hearing-manager", "hearing-viewer"));

        roleAssignmentService.assignUserRoles(userId, userAuth, request);
        log.info("Assigned roles successfully");
    }

    private void assignCaseAllocatorToSystemUser(String userAuth) {
        log.info("Attempting to assign case allocator to system user");
        String userId = userService.getUserInfo(userAuth).getUid();
        RoleRequest roleRequest = new RoleRequest()
            .setAssignerId(userId)
            .setReference(CASE_ALLOCATOR_SYSTEM_USER_REFERENCE)
            .setProcess(SYSTEM_USER_PROCESS)
            .setReplaceExisting(true);

        RoleAssignmentRequest request = new RoleAssignmentRequest()
            .setRoleRequest(roleRequest)
            .setRequestedRoles(createAllocatedSystemRoles(userId, CIVIL, GENERAL_APPLICATION));

        roleAssignmentService.assignUserRoles(userId, userAuth, request);
        log.info("Assigned case allocator roles successfully");
    }

    /**
     * Hearing roles for the system user, one per role name per case type.
     *
     * <p>HMC checks the caller's role assignment against the case's own case type, so a role scoped
     * to {@code CIVIL} alone does not let the system user read a hearing on a general application:
     * HMC answers 403 "User requires a Role Assignment with attributes matching the case's
     * jurisdiction or case type". That is what stopped the hearing notice being generated for a
     * listed general application, even though the poll had already found the hearing.</p>
     *
     * <p>Both roles are granted for both case types because the notice path reads the hearing and
     * then acknowledges it back to HMC, so viewing alone is not enough. {@code case-allocator} has
     * covered both case types since general applications were added; these were missed.</p>
     */
    private List<RoleAssignment> createHearingSystemRoles(String userId, String... roleNames) {
        return Arrays.stream(roleNames)
            .flatMap(roleName -> Stream.of(CIVIL, GENERAL_APPLICATION)
                .map(caseType -> new RoleAssignment()
                    .setActorId(userId)
                    .setActorIdType("IDAM")
                    .setRoleType(RoleType.ORGANISATION)
                    .setClassification("PUBLIC")
                    .setGrantType(GrantType.STANDARD)
                    .setRoleCategory(RoleCategory.SYSTEM)
                    .setRoleName(roleName)
                    .setAttributes(Map.of("jurisdiction", CIVIL, "caseType", caseType))
                    .setReadOnly(false)))
            .toList();
    }

    private List<RoleAssignment> createAllocatedSystemRoles(String userId, String... caseTypes) {
        return Arrays.asList(caseTypes).stream().map(caseType -> new RoleAssignment()
            .setActorId(userId)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("case-allocator")
            .setAttributes(Map.of("jurisdiction", CIVIL, "caseType", caseType))
            .setReadOnly(false)).toList();
    }

    private String getSystemUserToken() {
        return userService.getAccessToken(systemUserConfig.getUserName(), systemUserConfig.getPassword());
    }
}
