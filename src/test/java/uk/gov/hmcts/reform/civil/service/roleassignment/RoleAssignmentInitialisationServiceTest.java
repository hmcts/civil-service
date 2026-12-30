package uk.gov.hmcts.reform.civil.service.roleassignment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.config.SystemUpdateUserConfiguration;
import uk.gov.hmcts.reform.civil.ras.model.RoleAssignment;
import uk.gov.hmcts.reform.civil.ras.model.RoleAssignmentRequest;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.RoleAssignmentsService;
import uk.gov.hmcts.reform.civil.service.UserService;
import uk.gov.hmcts.reform.idam.client.models.UserInfo;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The system user's hearing roles decide whether HMC will let us read a hearing. HMC matches the
 * caller's role assignment against the case's own case type, so a role scoped to CIVIL alone means
 * a 403 on a general application and no hearing notice, with nothing in our own logs to explain it.
 * See DTSCCI-7333.
 */
@ExtendWith(MockitoExtension.class)
class RoleAssignmentInitialisationServiceTest {

    private static final String USER_ID = "system-user-id";

    @Mock
    private SystemUpdateUserConfiguration systemUserConfig;
    @Mock
    private RoleAssignmentsService roleAssignmentService;
    @Mock
    private UserService userService;
    @Mock
    private FeatureToggleService featureToggleService;

    private RoleAssignmentInitialisationService service;

    @BeforeEach
    void setUp() {
        service = new RoleAssignmentInitialisationService(
            systemUserConfig, roleAssignmentService, userService, featureToggleService);
        when(userService.getAccessToken(any(), any())).thenReturn("token");
        when(userService.getUserInfo(anyString()))
            .thenReturn(UserInfo.builder().uid(USER_ID).build());
    }

    @Test
    void shouldGrantHearingRolesForBothCivilAndGeneralApplication() {
        service.initialiseUserRolesOnStartUp();

        List<RoleAssignment> hearingRoles = capturedRoles().stream()
            .filter(r -> r.getRoleName().startsWith("hearing-"))
            .toList();

        assertThat(hearingRoles)
            .describedAs("each hearing role must exist for both case types or HMC answers 403 on a GA")
            .extracting(r -> r.getRoleName() + "/" + r.getAttributes().get("caseType"))
            .containsExactlyInAnyOrder(
                "hearing-manager/CIVIL",
                "hearing-manager/GENERALAPPLICATION",
                "hearing-viewer/CIVIL",
                "hearing-viewer/GENERALAPPLICATION");
    }

    @Test
    void shouldKeepEveryHearingRoleInTheCivilJurisdiction() {
        service.initialiseUserRolesOnStartUp();

        assertThat(capturedRoles())
            .filteredOn(r -> r.getRoleName().startsWith("hearing-"))
            .allSatisfy(r -> {
                assertThat(r.getAttributes()).containsEntry("jurisdiction", "CIVIL");
                assertThat(r.getActorId()).isEqualTo(USER_ID);
            });
    }

    @Test
    void shouldStillGrantCaseAllocatorForBothCaseTypes() {
        service.initialiseUserRolesOnStartUp();

        assertThat(capturedRoles())
            .filteredOn(r -> "case-allocator".equals(r.getRoleName()))
            .extracting(r -> (String) r.getAttributes().get("caseType"))
            .containsExactlyInAnyOrder("CIVIL", "GENERALAPPLICATION");
    }

    private List<RoleAssignment> capturedRoles() {
        ArgumentCaptor<RoleAssignmentRequest> captor =
            ArgumentCaptor.forClass(RoleAssignmentRequest.class);
        verify(roleAssignmentService, atLeastOnce())
            .assignUserRoles(anyString(), anyString(), captor.capture());
        return captor.getAllValues().stream()
            .flatMap(r -> r.getRequestedRoles().stream())
            .toList();
    }
}
