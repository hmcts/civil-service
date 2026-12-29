package uk.gov.hmcts.reform.civil.cftlib;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.rse.ccd.lib.api.CFTLib;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * The judge's role assignment is local setup that is easy to get subtly wrong and hard to debug:
 * a wrong role name or region leaves the judge able to authenticate but unable to see the case, and
 * CCD reports that as a bare 404 on the events endpoint rather than anything naming the cause. These
 * assertions pin the values the API tests depend on. See DTSCCI-7333.
 */
class CivilCftlibConfigTest {

    private static final String JUDGE_EMAIL = "EMP42506@ejudiciary.net";

    @Test
    @SneakyThrows
    void grantJudicialRolesGivesTheJudgeTheRolesTheApiTestsNeed() {
        JsonNode assignments = captureJudicialRoleAssignments();

        assertThat(assignments).hasSize(1);
        JsonNode entry = assignments.get(0);

        // The IDAM simulator derives each user's id from their email, so this has to match or the
        // assignment lands on a user that never signs in.
        assertThat(entry.get("id").asText())
            .isEqualTo(UUID.nameUUIDFromBytes(JUDGE_EMAIL.getBytes(StandardCharsets.UTF_8)).toString());
        assertThat(entry.get("overrideAll").asBoolean()).isFalse();

        List<String> roleNames = new ArrayList<>();
        entry.get("roleAssignments").forEach(role -> roleNames.add(role.get("roleName").asText()));
        assertThat(roleNames).containsExactlyInAnyOrder("judge", "case-allocator", "hearing-viewer");
    }

    @Test
    @SneakyThrows
    void grantJudicialRolesScopesEveryRoleToCivilAndTheRegionTheApiTestsUse() {
        JsonNode assignments = captureJudicialRoleAssignments();

        JsonNode roles = assignments.get(0).get("roleAssignments");
        assertThat(roles).isNotEmpty();

        roles.forEach(role -> {
            assertThat(role.get("roleType").asText()).isEqualTo("ORGANISATION");
            assertThat(role.get("roleCategory").asText()).isEqualTo("JUDICIAL");
            assertThat(role.get("grantType").asText()).isEqualTo("STANDARD");
            assertThat(role.get("classification").asText()).isEqualTo("PUBLIC");
            assertThat(role.get("readOnly").asBoolean()).isFalse();
            // Region 2 matches judgeUser2WithRegionId2 in civil-ccd-definition's e2e/config.js.
            assertThat(role.get("attributes").get("jurisdiction").asText()).isEqualTo("CIVIL");
            assertThat(role.get("attributes").get("region").asText()).isEqualTo("2");
        });
    }

    @SneakyThrows
    private JsonNode captureJudicialRoleAssignments() {
        CFTLib lib = mock(CFTLib.class);

        new CivilCftlibConfig().grantJudicialRoles(lib);

        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(lib).configureRoleAssignments(payload.capture());
        return new ObjectMapper().readTree(payload.getValue());
    }
}
