package uk.gov.hmcts.reform.civil.multiparty;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import uk.gov.hmcts.ccd.sdk.CaseEventContext;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.BaseIntegrationTest;
import uk.gov.hmcts.reform.civil.callback.DecentralisedCallbackHandler;
import uk.gov.hmcts.reform.civil.enums.CaseRole;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseType;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.multiparty.bridge.LegacySlotSync;
import uk.gov.hmcts.reform.civil.multiparty.bridge.MultipartyCaseEventHook;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.state.LineTransition;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.service.CoreCaseUserService;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * The existing defendant response event, run through its own handler, with the claim lines following it. The test
 * stores what the handler returns and calls the hook, as the decentralised runtime does when it saves the event. Two
 * defendants have a firm each and only the first responds: the existing journey leaves the case where it was until
 * the second responds, while the first defendant's line moves on and the claimant can already answer it.
 */
@TestPropertySource(properties = {"civil.decentralised.enabled=true", "multiparty.enabled=true", "multiparty.record-events.enabled=true"})
public class MultipartyDefendantResponseIntegrationTest extends BaseIntegrationTest {

    private static final long CASE = 1700000000000201L;

    @Autowired
    private DecentralisedCallbackHandler handler;
    @Autowired
    private MultipartyCaseEventHook hook;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private CaseGraphStore store;
    @Autowired
    private CaseGraphLoader loader;
    @MockitoBean
    private CoreCaseUserService coreCaseUserService;

    @BeforeEach
    void clear() {
        store.delete(CASE);
        jdbcTemplate.update("delete from ccd.case_data where reference = ?", CASE);
        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(CaseRole.RESPONDENTSOLICITORONE)))
            .thenReturn(true);
        when(coreCaseUserService.userHasCaseRole(any(), any(), eq(CaseRole.RESPONDENTSOLICITORTWO)))
            .thenReturn(false);
    }

    @Test
    void firstDefendantsResponseThroughTheExistingHandlerMovesTheirLineOnly() {
        CaseData before = CaseDataBuilder.builder()
            .atStateNotificationAcknowledged()
            .multiPartyClaimTwoDefendantSolicitors()
            .ccdCaseReference(CASE)
            .build();
        CaseData submitted = CaseDataBuilder.builder()
            .atStateNotificationAcknowledged()
            .multiPartyClaimTwoDefendantSolicitors()
            .ccdCaseReference(CASE)
            .respondent1ClaimResponseType(RespondentResponseType.FULL_DEFENCE)
            .build();
        // What the event's about-to-start callback puts on the case for the response pages to edit.
        submitted.setRespondent1Copy(submitted.getRespondent1());
        submitted.setRespondent2Copy(submitted.getRespondent2());
        CallbackRequest request = CallbackRequest.builder()
            .eventId("DEFENDANT_RESPONSE")
            .caseDetails(details(submitted))
            .caseDetailsBefore(details(before))
            .build();
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.AUTHORIZATION, BEARER_TOKEN);

        JsonNode response = (JsonNode) handler.handle("/cases/callbacks/about-to-submit", request, headers);

        // The existing journey: accepted, but no new state and no date for the claimant yet.
        assertThat(response.path("errors")).isEmpty();
        assertThat(response.path("state").isMissingNode() || response.path("state").isNull()).isTrue();
        assertThat(response.path("data").path("applicant1ResponseDeadline").isMissingNode()).isTrue();

        // The lines: converted from the case as it was, then the first defendant's response applied.
        saveEvent("DEFENDANT_RESPONSE", response.path("data"), 1);
        CaseGraph graph = loader.load(CASE);
        ClaimLineEntity first = line(graph, LegacySlot.RESPONDENT1);
        ClaimLineEntity second = line(graph, LegacySlot.RESPONDENT2);
        assertThat(first.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(first.getResponseType()).isEqualTo(ResponseType.FULL_DEFENCE);
        assertThat(first.getStepDeadline()).isNotNull();
        assertThat(second.getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        assertThat(new CaseLedger(graph).available(first.getId(), LocalDateTime.now()))
            .extracting(LineTransition::action).contains(LineAction.PROCEED);

        // A later existing event changes the first defendant's name in the case: the tables follow, so reading
        // the numbered fields from the tables gives what the event wrote.
        ObjectNode changed = response.path("data").deepCopy();
        ((ObjectNode) changed.path("respondent1")).put("companyName", "Renamed Ltd").put("partyName", "Renamed Ltd");
        saveEvent("MANAGE_CONTACT_INFORMATION", changed, 2);

        CaseGraph after = loader.load(CASE);
        assertThat(after.party(after.defendantPartyId(line(after, LegacySlot.RESPONDENT1))).orElseThrow().getName())
            .isEqualTo("Renamed Ltd");
        assertThat(line(after, LegacySlot.RESPONDENT1).getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(LegacySlotSync.differences(
            after, objectMapper.convertValue(changed, new TypeReference<Map<String, Object>>() { }))).isEmpty();
    }

    /** Stores the case as the runtime does when it saves an event, then runs the hook the runtime would run. */
    private void saveEvent(String eventId, JsonNode data, long revision) {
        jdbcTemplate.update("delete from ccd.case_data where reference = ?", CASE);
        jdbcTemplate.update(
            """
                insert into ccd.case_data (id, reference, security_classification, jurisdiction, case_type_id, state,
                                           data)
                values (?, ?, 'PUBLIC'::ccd.securityclassification, 'CIVIL', 'CIVIL', ?, ?::jsonb)
                """,
            CASE, CASE, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", data.toString());
        hook.afterCaseEvent(new CaseEventContext(CASE, "CIVIL", "CIVIL", eventId, revision, revision));
    }

    private CaseDetails details(CaseData caseData) {
        Map<String, Object> data = objectMapper.convertValue(
            objectMapper.valueToTree(caseData), new TypeReference<Map<String, Object>>() { });
        return CaseDetails.builder()
            .id(CASE)
            .caseTypeId("CIVIL")
            .state("AWAITING_RESPONDENT_ACKNOWLEDGEMENT")
            .data(data)
            .build();
    }

    private static ClaimLineEntity line(CaseGraph graph, LegacySlot slot) {
        return graph.lines().stream()
            .filter(l -> graph.party(graph.defendantPartyId(l)).orElseThrow().getLegacySlot() == slot)
            .findFirst().orElseThrow();
    }
}
