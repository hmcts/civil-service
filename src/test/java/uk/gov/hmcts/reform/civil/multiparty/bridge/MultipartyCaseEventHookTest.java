package uk.gov.hmcts.reform.civil.multiparty.bridge;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import uk.gov.hmcts.ccd.sdk.CaseEventContext;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.util.ArrayList;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class MultipartyCaseEventHookTest {

    private static final long CASE = 1_700_000_000_000_001L;

    // An unspecified 2v1 case just after the defendant answered the two claimants differently.
    private static final String TWO_V_ONE_ANSWERED_APART = """
        {"CaseAccessCategory": "UNSPEC_CLAIM", "issueDate": "2026-01-05",
         "applicant1": {"type": "INDIVIDUAL", "individualFirstName": "Asha", "individualLastName": "Patel"},
         "applicant2": {"type": "INDIVIDUAL", "individualFirstName": "Tom", "individualLastName": "Reid"},
         "addApplicant2": "Yes",
         "respondent1": {"type": "COMPANY", "companyName": "Dale Joinery Ltd"},
         "applicant1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-C"}},
         "respondent1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-A"}},
         "claimDetailsNotificationDate": "2026-01-10T10:00:00",
         "respondent1ResponseDeadline": "2026-01-24T16:00:00",
         "respondent1ResponseDate": "2026-01-20T10:00:00",
         "respondent1ClaimResponseType": "FULL_DEFENCE",
         "respondent1ClaimResponseTypeToApplicant2": "FULL_ADMISSION"}
        """;

    private final CaseGraphLoader loader = mock(CaseGraphLoader.class);
    private final CaseGraphStore store = mock(CaseGraphStore.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final MultipartyCaseEventHook hook = new MultipartyCaseEventHook(loader, store, jdbc, new ObjectMapper());

    @Test
    void serviceOwnedEventsAreLeftAloneBecauseTheStoredCaseHasNothingNewForThem() {
        hook.afterCaseEvent(new CaseEventContext(CASE, "CIVIL", "CIVIL", "ext:actOnClaim", 1L, 2L));

        verifyNoInteractions(loader, store, jdbc);
    }

    @Test
    void responseThatAnswersTwoClaimantsDifferentlyGivesEachTheirOwnLineAndAnswer() {
        when(loader.load(CASE)).thenReturn(empty());
        when(jdbc.queryForMap(anyString(), eq(CASE)))
            .thenReturn(Map.of("state", "AWAITING_APPLICANT_INTENTION", "data", TWO_V_ONE_ANSWERED_APART));

        hook.afterCaseEvent(new CaseEventContext(CASE, "CIVIL", "CIVIL", "DEFENDANT_RESPONSE", 1L, 2L));

        ArgumentCaptor<CaseGraph> saved = ArgumentCaptor.forClass(CaseGraph.class);
        verify(store).save(saved.capture());
        CaseGraph graph = saved.getValue();
        assertThat(graph.claims().getFirst().isJointlyHeld()).isFalse();
        assertThat(graph.lines()).hasSize(2).allMatch(l -> l.getState() == LineState.AWAITING_CLAIMANT);
        assertThat(claimantOf(graph, ResponseType.FULL_DEFENCE)).isEqualTo("Asha Patel");
        assertThat(claimantOf(graph, ResponseType.FULL_ADMISSION)).isEqualTo("Tom Reid");
        assertThat(LegacyProjection.project(graph))
            .containsEntry("respondent1ClaimResponseType", "FULL_DEFENCE")
            .containsEntry("respondent1ClaimResponseTypeToApplicant2", "FULL_ADMISSION");
    }

    private static String claimantOf(CaseGraph graph, ResponseType type) {
        ClaimLineEntity line = graph.lines().stream()
            .filter(l -> l.getResponseType() == type).findFirst().orElseThrow();
        return graph.party(graph.claimantPartyIds(line).iterator().next()).orElseThrow().getName();
    }

    private static CaseGraph empty() {
        return new CaseGraph(CASE, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                             new ArrayList<>(), new ArrayList<>());
    }
}
