package uk.gov.hmcts.reform.civil.multiparty.bridge;

import uk.gov.hmcts.reform.civil.multiparty.state.Actor;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import java.util.Set;
import java.time.LocalDate;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.migration.LegacyBackfill;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.state.LineTransition;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class LegacyEventReplayTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // An unspecified claim against two defendants with a firm each, served and awaiting both responses.
    private static final String ONE_V_TWO_SERVED = """
        {"CaseAccessCategory": "UNSPEC_CLAIM", "issueDate": "2026-01-05",
         "applicant1": {"type": "COMPANY", "companyName": "Northern Lettings Ltd"},
         "respondent1": {"type": "COMPANY", "companyName": "Dale Joinery Ltd"},
         "respondent2": {"type": "COMPANY", "companyName": "Fell Roofing Ltd"},
         "addRespondent2": "Yes", "respondent2SameLegalRepresentative": "No",
         "applicant1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-C"}},
         "respondent1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-A"}},
         "respondent2OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-B"}},
         "claimDetailsNotificationDate": "2026-01-10T10:00:00",
         "respondent1ResponseDeadline": "2026-01-24T16:00:00", "respondent2ResponseDeadline": "2026-01-24T16:00:00"}
        """;

    @Test
    void firstDefendantsResponseMovesOnlyTheirLineAndTheClaimantCanActOnIt() {
        Map<String, Object> before = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", before).graph();

        // What the existing handler returns when only the first defendant's firm has responded: it sets no
        // deadline for the claimant, who waits for the second defendant.
        Map<String, Object> after = new HashMap<>(before);
        after.put("respondent1ResponseDate", "2026-01-20T10:00:00");
        after.put("respondent1ClaimResponseType", "FULL_DEFENCE");
        List<String> done = LegacyEventReplay.apply(graph, "DEFENDANT_RESPONSE", after);

        ClaimLineEntity first = line(graph, LegacySlot.RESPONDENT1);
        ClaimLineEntity second = line(graph, LegacySlot.RESPONDENT2);
        assertThat(done).hasSize(1);
        assertThat(first.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(first.getStepDeadline()).isEqualTo(LocalDateTime.of(2026, 2, 17, 10, 0));
        assertThat(second.getState()).isEqualTo(LineState.AWAITING_RESPONSE);

        LocalDateTime now = LocalDateTime.of(2026, 1, 21, 9, 0);
        CaseLedger ledger = new CaseLedger(graph);
        assertThat(ledger.available(first.getId(), now)).extracting(LineTransition::action)
            .contains(LineAction.PROCEED, LineAction.DO_NOT_PROCEED);
        assertThat(ledger.available(second.getId(), now)).extracting(LineTransition::action)
            .doesNotContain(LineAction.PROCEED);
    }

    @Test
    void secondDefendantRespondingDifferentlyKeepsTheCaseOnline() {
        Map<String, Object> after = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", after).graph();
        after.put("respondent1ResponseDate", "2026-01-20T10:00:00");
        after.put("respondent1ClaimResponseType", "FULL_DEFENCE");
        LegacyEventReplay.apply(graph, "DEFENDANT_RESPONSE", after);

        after.put("respondent2ResponseDate", "2026-01-22T10:00:00");
        after.put("respondent2ClaimResponseType", "FULL_ADMISSION");
        List<String> done = LegacyEventReplay.apply(graph, "DEFENDANT_RESPONSE", after);

        // The first defendant's response is not recorded twice, and each line carries its own answer.
        assertThat(done).hasSize(1);
        assertThat(line(graph, LegacySlot.RESPONDENT1).getResponseType()).isEqualTo(ResponseType.FULL_DEFENCE);
        ClaimLineEntity second = line(graph, LegacySlot.RESPONDENT2);
        assertThat(second.getResponseType()).isEqualTo(ResponseType.FULL_ADMISSION);
        assertThat(new CaseLedger(graph).available(second.getId(), LocalDateTime.of(2026, 1, 23, 9, 0)))
            .extracting(LineTransition::action).contains(LineAction.REQUEST_JUDGMENT_ON_ADMISSION);
        assertThat(LegacyProjection.project(graph))
            .containsEntry("respondent1ClaimResponseType", "FULL_DEFENCE")
            .containsEntry("respondent2ClaimResponseType", "FULL_ADMISSION");
    }

    @Test
    void otherEventsChangeNothing() {
        Map<String, Object> data = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", data).graph();
        data.put("respondent1ResponseDate", "2026-01-20T10:00:00");
        data.put("respondent1ClaimResponseType", "FULL_DEFENCE");

        assertThat(LegacyEventReplay.apply(graph, "ADD_CASE_NOTE", data)).isEmpty();
        assertThat(line(graph, LegacySlot.RESPONDENT1).getState()).isEqualTo(LineState.AWAITING_RESPONSE);
    }

    @Test
    void laterWritesToTheNumberedFieldsReachTheTablesAndNothingDiffers() {
        Map<String, Object> stored = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", stored).graph();
        assertThat(LegacySlotSync.differences(graph, stored)).isEmpty();

        // An existing event renames a defendant, and another extends the second defendant's time.
        stored.put("respondent1", Map.of("type", "COMPANY", "companyName", "Dale Joinery (2026) Ltd"));
        stored.put("respondent2ResponseDeadline", "2026-02-07T16:00:00");
        assertThat(LegacySlotSync.differences(graph, stored))
            .containsExactlyInAnyOrder("respondent1", "respondent2ResponseDeadline");

        LegacySlotSync.copy(graph, stored, LocalDate.of(2026, 1, 21));

        assertThat(LegacySlotSync.differences(graph, stored)).isEmpty();
        assertThat(line(graph, LegacySlot.RESPONDENT2).getResponseDeadline())
            .isEqualTo(LocalDateTime.of(2026, 2, 7, 16, 0));
        assertThat(LegacyProjection.project(graph).get("respondent1")).isEqualTo(stored.get("respondent1"));
    }

    @Test
    void changeOfSolicitorEndsOneEngagementAndStartsAnother() {
        Map<String, Object> stored = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", stored).graph();
        final LocalDate changed = LocalDate.of(2026, 2, 1);
        final ClaimLineEntity first = line(graph, LegacySlot.RESPONDENT1);
        final ClaimLineEntity second = line(graph, LegacySlot.RESPONDENT2);

        // Notice of Change: a new firm for the first defendant; the second defendant loses its solicitor.
        stored.put("respondent1OrganisationPolicy", Map.of("Organisation", Map.of("OrganisationID", "ORG-NEW")));
        stored.put("respondent2OrganisationPolicy", Map.of("OrgPolicyCaseAssignedRole", "[RESPONDENTSOLICITORTWO]"));
        LegacySlotSync.copy(graph, stored, changed);

        assertThat(graph.engagements())
            .filteredOn(e -> e.getPartyId().equals(graph.defendantPartyId(first)))
            .extracting(e -> e.getOrganisationId(), e -> e.getEndsOn())
            .containsExactlyInAnyOrder(tuple("ORG-A", changed), tuple("ORG-NEW", null));
        assertThat(new AccessPolicy(graph, CaseUser.professional("u", "ORG-A"), changed).hasAccess()).isFalse();
        assertThat(new AccessPolicy(graph, CaseUser.professional("u", "ORG-NEW"), changed)
                       .mayAct(first, Actor.DEFENDANT, Set.of())).isTrue();
        assertThat(new AccessPolicy(graph, CaseUser.professional("u", "ORG-B"), changed).hasAccess()).isFalse();
        assertThat(graph.representativesOf(graph.defendantPartyId(second), second.getClaimId(), changed)).isEmpty();

        // nothing more changes when the same case is copied again
        int rows = graph.engagements().size();
        LegacySlotSync.copy(graph, stored, changed.plusDays(1));
        assertThat(graph.engagements()).hasSize(rows);
    }

    @Test
    void claimantsDeadlineToAnswerTheDefenceIsNotCopiedOntoTheirCounterclaim() {
        Map<String, Object> stored = data(ONE_V_TWO_SERVED);
        CaseGraph graph = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", stored).graph();
        CaseLedger ledger = new CaseLedger(graph);
        UUID claimant = graph.parties().stream()
            .filter(p -> p.getLegacySlot() == LegacySlot.APPLICANT1).findFirst().orElseThrow().getId();
        UUID firstDefendant = graph.defendantPartyId(line(graph, LegacySlot.RESPONDENT1));
        ClaimEntity counterclaim = ledger.addClaim(
            ClaimKind.COUNTERCLAIM, ClaimCategory.SPEC, graph.claims().getFirst().getId(), "Unpaid invoice",
            null, List.of(firstDefendant), List.of(claimant));
        LocalDateTime issued = LocalDateTime.of(2026, 1, 20, 10, 0);
        ledger.issue(counterclaim.getId(), issued);
        ClaimLineEntity counterclaimLine = graph.lines(counterclaim.getId()).getFirst();

        stored.put("applicant1ResponseDeadline", "2026-03-01T16:00:00");
        LegacySlotSync.copy(graph, stored, LocalDate.of(2026, 1, 21));

        assertThat(counterclaimLine.getResponseDeadline()).isEqualTo(issued.plusDays(28));
    }

    private static ClaimLineEntity line(CaseGraph graph, LegacySlot slot) {
        return graph.lines().stream()
            .filter(l -> graph.party(graph.defendantPartyId(l)).orElseThrow().getLegacySlot() == slot)
            .findFirst().orElseThrow();
    }

    private static Map<String, Object> data(String json) {
        try {
            return MAPPER.readValue(json, new TypeReference<>() { });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
