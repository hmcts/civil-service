package uk.gov.hmcts.reform.civil.service.userroleassignment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
import uk.gov.hmcts.reform.civil.service.roleassignment.RoleAssignmentInitialisationService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoleInitialisationServiceTest {

    private static final String USER_AUTH = "user-auth";
    private static final String USER_ID = "user-id";
    private static final String USERNAME = "user";
    private static final String PASSWORD = "password";

    @Mock
    private SystemUpdateUserConfiguration systemUserConfig;
    @Mock
    private RoleAssignmentsService roleAssignmentService;
    @Mock
    private UserService userService;
    @Mock
    private FeatureToggleService featureToggleService;
    @InjectMocks
    private RoleAssignmentInitialisationService roleInitialisationService;

    @BeforeEach
    void setUpTests() {
        when(systemUserConfig.getUserName()).thenReturn(USERNAME);
        when(systemUserConfig.getPassword()).thenReturn(PASSWORD);
        when(userService.getAccessToken(USERNAME, PASSWORD)).thenReturn(USER_AUTH);
        when(userService.getUserInfo(USER_AUTH)).thenReturn(UserInfo.builder().uid(USER_ID).build());
    }

    @Test
    void shouldCallRoleAssignmentServiceWithExpectedRequest() {
        RoleRequest roleRequest = new RoleRequest()
            .setAssignerId(USER_ID)
            .setReference("civil-hearings-system-user")
            .setProcess("civil-system-user")
            .setReplaceExisting(true);

        RoleAssignment hearingManager = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("hearing-manager")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "CIVIL"))
            .setReadOnly(false);

        RoleAssignment hearingViewer = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("hearing-viewer")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "CIVIL"))
            .setReadOnly(false);

        // HMC matches the caller's role assignment against the case's own case type, so without
        // these a hearing on a general application is refused with a 403. See DTSCCI-7412.
        RoleAssignment hearingManagerGa = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("hearing-manager")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "GENERALAPPLICATION"))
            .setReadOnly(false);
        RoleAssignment hearingViewerGa = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("hearing-viewer")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "GENERALAPPLICATION"))
            .setReadOnly(false);

        RoleAssignmentRequest expected = new RoleAssignmentRequest()
            .setRoleRequest(roleRequest)
            .setRequestedRoles(List.of(hearingManager, hearingManagerGa, hearingViewer, hearingViewerGa));

        roleInitialisationService.initialiseUserRolesOnStartUp();

        verify(roleAssignmentService, times(1))
            .assignUserRoles(eq(USER_ID), eq(USER_AUTH), eq(expected));
    }

    @Test
    void shouldCallRoleAssignmentServiceWithExpectedRequest_caseAllocator() {
        RoleRequest roleRequest = new RoleRequest()
            .setAssignerId(USER_ID)
            .setReference("civil-case-allocator-system-user")
            .setProcess("civil-system-user")
            .setReplaceExisting(true);

        RoleAssignment allocatorCivil = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("case-allocator")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "CIVIL"))
            .setReadOnly(false);

        RoleAssignment allocatorGa = new RoleAssignment()
            .setActorId(USER_ID)
            .setActorIdType("IDAM")
            .setRoleType(RoleType.ORGANISATION)
            .setClassification("PUBLIC")
            .setGrantType(GrantType.STANDARD)
            .setRoleCategory(RoleCategory.SYSTEM)
            .setRoleName("case-allocator")
            .setAttributes(Map.of("jurisdiction", "CIVIL", "caseType", "GENERALAPPLICATION"))
            .setReadOnly(false);

        RoleAssignmentRequest expected = new RoleAssignmentRequest()
            .setRoleRequest(roleRequest)
            .setRequestedRoles(List.of(allocatorCivil, allocatorGa));

        roleInitialisationService.initialiseUserRolesOnStartUp();

        verify(roleAssignmentService, times(1))
            .assignUserRoles(eq(USER_ID), eq(USER_AUTH), eq(expected));
    }

}
