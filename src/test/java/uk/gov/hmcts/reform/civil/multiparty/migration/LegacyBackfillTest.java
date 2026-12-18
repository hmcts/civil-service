package uk.gov.hmcts.reform.civil.multiparty.migration;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.Visibility;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.state.CaseStateDeriver;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyBackfillTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String ONE_V_ONE = """
        {"CaseAccessCategory": "SPEC_CLAIM", "issueDate": "2026-01-05", "totalClaimAmount": 8500,
         "applicant1": {"type": "COMPANY", "companyName": "Northern Lettings Ltd", "partyName": "Northern Lettings Ltd"},
         "respondent1": {"type": "INDIVIDUAL", "individualFirstName": "Sam", "individualLastName": "Dale"},
         "applicant1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-C"}},
         "respondent1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-A"}},
         "respondent1ResponseDeadline": "2026-02-02T16:00:00"}
        """;
    private static final String ONE_V_TWO_DIVERGENT_OFFLINE = """
        {"CaseAccessCategory": "SPEC_CLAIM", "issueDate": "2026-01-05", "totalClaimAmount": 24000,
         "applicant1": {"type": "COMPANY", "companyName": "Northern Lettings Ltd"},
         "respondent1": {"type": "COMPANY", "companyName": "Dale Joinery Ltd"},
         "respondent2": {"type": "COMPANY", "companyName": "Fell Roofing Ltd"},
         "addRespondent2": "Yes", "respondent2SameLegalRepresentative": "No",
         "applicant1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-C"}},
         "respondent1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-A"}},
         "respondent2OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-B"}},
         "respondent1ResponseDeadline": "2026-02-02T16:00:00", "respondent2ResponseDeadline": "2026-02-02T16:00:00",
         "respondent1ResponseDate": "2026-01-20T10:00:00", "respondent2ResponseDate": "2026-01-22T10:00:00",
         "respondent1ClaimResponseTypeForSpec": "FULL_DEFENCE",
         "respondent2ClaimResponseTypeForSpec": "FULL_ADMISSION",
         "applicant1ResponseDeadline": "2026-02-19T16:00:00"}
        """;
    private static final String TWO_V_ONE_SAME_FIRM = """
        {"CaseAccessCategory": "UNSPEC_CLAIM", "issueDate": "2026-01-05",
         "applicant1": {"type": "INDIVIDUAL", "individualFirstName": "Asha", "individualLastName": "Patel"},
         "applicant2": {"type": "INDIVIDUAL", "individualFirstName": "Tom", "individualLastName": "Reid"},
         "addApplicant2": "Yes",
         "respondent1": {"type": "COMPANY", "companyName": "Dale Joinery Ltd"},
         "applicant1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-C"}},
         "respondent1OrganisationPolicy": {"Organisation": {"OrganisationID": "ORG-A"}},
         "claimNotificationDeadline": "2026-05-05T23:59:59"}
        """;

    @Test
    void oneVOneConvertsAndProjectsBackToTheSameParties() {
        Map<String, Object> data = data(ONE_V_ONE);
        LegacyBackfill.Result result = LegacyBackfill.convert(1L, "AWAITING_RESPONDENT_ACKNOWLEDGEMENT", data);
        CaseGraph graph = result.graph();

        assertThat(result.notes()).isEmpty();
        assertThat(graph.lines()).hasSize(1);
        assertThat(graph.lines().getFirst().getState()).isEqualTo(LineState.AWAITING_RESPONSE);
        assertThat(graph.parties()).extracting("name").containsExactly("Northern Lettings Ltd", "Sam Dale");
        Map<String, Object> projected = LegacyProjection.project(graph);
        assertThat(projected.get("applicant1")).isEqualTo(data.get("applicant1"));
        assertThat(projected.get("respondent1")).isEqualTo(data.get("respondent1"));
        assertThat(projected.get("respondent1ResponseDeadline")).isEqualTo("2026-02-02T16:00");
        assertThat(projected).containsEntry("addRespondent2", "No");
        assertThat(CaseStateDeriver.derive(graph)).contains(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);
    }

    @Test
    void caseTakenOfflineForDivergentResponsesCanCarryOnOnline() {
        LegacyBackfill.Result result = LegacyBackfill.convert(
            2L, "PROCEEDS_IN_HERITAGE_SYSTEM", data(ONE_V_TWO_DIVERGENT_OFFLINE));
        CaseGraph graph = result.graph();
        ClaimLineEntity defended = line(graph, ResponseType.FULL_DEFENCE);
        ClaimLineEntity admitted = line(graph, ResponseType.FULL_ADMISSION);

        assertThat(graph.claims().getFirst().getHold()).isEqualTo(Hold.OFFLINE);
        assertThat(defended.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(admitted.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(CaseStateDeriver.derive(graph)).contains(CaseState.PROCEEDS_IN_HERITAGE_SYSTEM);

        // Had the case not been sent offline, each line is at a step the model can carry on from.
        graph.claims().getFirst().setHold(Hold.NONE);
        CaseLedger ledger = new CaseLedger(graph);
        LocalDateTime now = LocalDateTime.of(2026, 1, 25, 9, 0);
        ledger.act(admitted.getId(), LineRequest.of(LineAction.REQUEST_JUDGMENT_ON_ADMISSION, now));
        ledger.act(defended.getId(), LineRequest.of(LineAction.PROCEED, now));
        assertThat(CaseStateDeriver.derive(graph)).contains(CaseState.JUDICIAL_REFERRAL);

        AccessPolicy firmA = new AccessPolicy(graph, CaseUser.professional("u", "ORG-A"), LocalDate.of(2026, 1, 25));
        assertThat(firmA.line(defended)).isEqualTo(Visibility.FULL);
        assertThat(firmA.line(admitted)).isEqualTo(Visibility.SUMMARY);
    }

    @Test
    void twoVOneIsOneLineForBothClaimantsWithOneFirm() {
        LegacyBackfill.Result result = LegacyBackfill.convert(3L, "CASE_ISSUED", data(TWO_V_ONE_SAME_FIRM));
        CaseGraph graph = result.graph();

        assertThat(graph.lines()).hasSize(1);
        assertThat(graph.claimantPartyIds(graph.lines().getFirst())).hasSize(2);
        assertThat(graph.lines().getFirst().getState()).isEqualTo(LineState.AWAITING_SERVICE);
        assertThat(graph.engagements()).hasSize(3);
        assertThat(graph.engagements()).extracting(e -> e.getOrganisationId())
            .containsExactlyInAnyOrder("ORG-C", "ORG-C", "ORG-A");
        assertThat(graph.claims().getFirst().isJointlyHeld()).isTrue();
        assertThat(LegacyProjection.project(graph)).containsEntry("addApplicant2", "Yes").containsKey("applicant2");
    }

    @Test
    void defendantWhoAnsweredTheTwoClaimantsDifferentlyIsOnALineForEach() {
        Map<String, Object> data = data(TWO_V_ONE_SAME_FIRM);
        data.put("claimDetailsNotificationDate", "2026-01-10T10:00:00");
        data.put("respondent1ResponseDate", "2026-01-20T10:00:00");
        data.put("respondent1ClaimResponseType", "FULL_DEFENCE");
        data.put("respondent1ClaimResponseTypeToApplicant2", "FULL_ADMISSION");

        LegacyBackfill.Result result = LegacyBackfill.convert(5L, "AWAITING_APPLICANT_INTENTION", data);
        CaseGraph graph = result.graph();

        assertThat(graph.claims()).hasSize(1);
        assertThat(graph.claims().getFirst().isJointlyHeld()).isFalse();
        assertThat(graph.lines()).hasSize(2);
        ClaimLineEntity defended = line(graph, ResponseType.FULL_DEFENCE);
        ClaimLineEntity admitted = line(graph, ResponseType.FULL_ADMISSION);
        assertThat(name(graph, defended)).containsExactly("Asha Patel");
        assertThat(name(graph, admitted)).containsExactly("Tom Reid");
        assertThat(admitted.getState()).isEqualTo(LineState.AWAITING_CLAIMANT);
        assertThat(result.notes()).anyMatch(note -> note.contains("answered the two claimants differently"));
    }

    @Test
    void numberedFieldsKeepEachClaimantsAnswerWhenTheLineIsSplit() {
        // Line order follows random ids, so convert many times: each answer must land in its own field every time.
        for (long reference = 100; reference < 120; reference++) {
            Map<String, Object> data = data(TWO_V_ONE_SAME_FIRM);
            data.put("claimDetailsNotificationDate", "2026-01-10T10:00:00");
            data.put("respondent1ResponseDate", "2026-01-20T10:00:00");
            data.put("respondent1ClaimResponseType", "FULL_DEFENCE");
            data.put("respondent1ClaimResponseTypeToApplicant2", "FULL_ADMISSION");

            Map<String, Object> projected = LegacyProjection.project(
                LegacyBackfill.convert(reference, "AWAITING_APPLICANT_INTENTION", data).graph());

            assertThat(projected)
                .containsEntry("respondent1ClaimResponseType", "FULL_DEFENCE")
                .containsEntry("respondent1ClaimResponseTypeToApplicant2", "FULL_ADMISSION")
                .containsEntry("respondent1ResponseDate", "2026-01-20T10:00");
        }
    }

    @Test
    void specifiedClaimAnsweredDifferentlyProjectsEachClaimantsField() {
        for (long reference = 200; reference < 220; reference++) {
            Map<String, Object> data = data(TWO_V_ONE_SAME_FIRM);
            data.put("CaseAccessCategory", "SPEC_CLAIM");
            data.put("respondent1ResponseDate", "2026-01-20T10:00:00");
            data.put("defendantSingleResponseToBothClaimants", "No");
            data.put("respondent1ClaimResponseTypeForSpec", "PART_ADMISSION");
            data.put("claimant1ClaimResponseTypeForSpec", "PART_ADMISSION");
            data.put("claimant2ClaimResponseTypeForSpec", "FULL_DEFENCE");

            CaseGraph graph = LegacyBackfill.convert(reference, "AWAITING_APPLICANT_INTENTION", data).graph();

            assertThat(name(graph, line(graph, ResponseType.PART_ADMISSION))).containsExactly("Asha Patel");
            assertThat(name(graph, line(graph, ResponseType.FULL_DEFENCE))).containsExactly("Tom Reid");
            assertThat(LegacyProjection.project(graph))
                .containsEntry("respondent1ClaimResponseTypeForSpec", "PART_ADMISSION")
                .containsEntry("claimant1ClaimResponseTypeForSpec", "PART_ADMISSION")
                .containsEntry("claimant2ClaimResponseTypeForSpec", "FULL_DEFENCE")
                .containsEntry("defendantSingleResponseToBothClaimants", "No");
        }
    }

    private static java.util.List<String> name(CaseGraph graph, ClaimLineEntity line) {
        return graph.claimantPartyIds(line).stream().map(id -> graph.party(id).orElseThrow().getName()).toList();
    }

    @Test
    void counterclaimResponseIsReportedNotSilentlyDropped() {
        Map<String, Object> data = data(ONE_V_ONE);
        data.put("respondent1ClaimResponseTypeForSpec", "COUNTER_CLAIM");
        data.put("respondent1ResponseDate", "2026-01-20T10:00:00");

        LegacyBackfill.Result result = LegacyBackfill.convert(4L, "PROCEEDS_IN_HERITAGE_SYSTEM", data);

        assertThat(result.notes()).singleElement().asString().contains("counterclaim");
    }

    private static ClaimLineEntity line(CaseGraph graph, ResponseType type) {
        return graph.lines().stream().filter(l -> l.getResponseType() == type).findFirst().orElseThrow();
    }

    @SneakyThrows
    private static Map<String, Object> data(String json) {
        return MAPPER.readValue(json, new TypeReference<>() { });
    }
}
