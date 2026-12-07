package uk.gov.hmcts.reform.civil.consumer;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.MockServerConfig;
import au.com.dius.pact.consumer.junit5.PactTestFor;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import uk.gov.hmcts.reform.ccd.client.model.CallbackRequest;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.cas.client.CaseAssignmentApi;
import uk.gov.hmcts.reform.civil.cas.model.DecisionRequest;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@PactTestFor(providerName = "acc_manageCaseAssignment")
@MockServerConfig(hostInterface = "localhost", port = "4454")
class NoticeOfChangeApiConsumerTest extends BaseContractTest {

    private static final String CASE_ROLE = "[RESPONDENTSOLICITORONE]";
    private static final Map<String, String> ROLE_ITEM = Map.of("code", CASE_ROLE, "label", CASE_ROLE);
    private static final CaseDetails DETAILS = CaseDetails.builder().id(1583841721773828L)
        .jurisdiction("CIVIL").caseTypeId("CIVIL").state("CASE_ISSUED")
        .data(Map.of("respondent1OrganisationPolicy", Map.of(
            "Organisation", Map.of("OrganisationID", "ORG5678"), "OrgPolicyCaseAssignedRole", CASE_ROLE
        ), "changeOrganisationRequestField", Map.of(
            "CaseRoleId", Map.of("value", ROLE_ITEM, "list_items", List.of(ROLE_ITEM)),
            "ApprovalStatus", "APPROVED",
            "OrganisationToAdd", Map.of("OrganisationID", "ORG1234"),
            "OrganisationToRemove", Map.of("OrganisationID", "ORG5678"),
            "RequestTimestamp", "2026-01-15T10:00:00",
            "CreatedBy", "solicitor@example.com"
        ))).build();

    @Autowired
    private CaseAssignmentApi client;

    @Pact(consumer = "civil_service")
    public RequestResponsePact applyDecision(PactDslWithProvider builder) throws Exception {
        return builder.given("A Civil case has an approved change of organisation")
            .uponReceiving("a Civil apply notice of change decision callback")
            .method("POST").path("/noc/apply-decision")
            .headers(AUTHORIZATION_HEADER, AUTHORIZATION_TOKEN, SERVICE_AUTHORIZATION_HEADER, SERVICE_AUTH_TOKEN)
            .body(createJsonObject(Map.of("case_details", DETAILS)), "application/json")
            .willRespondWith().status(200)
            .body(new PactDslJsonBody().object("data")
                .object("respondent1OrganisationPolicy").object("Organisation")
                .stringType("OrganisationID", "ORG1234").closeObject().closeObject().closeObject()).toPact();
    }

    @Test
    @PactTestFor(pactMethod = "applyDecision")
    void appliesDecision() {
        var response = client.applyDecision(AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN,
                                            DecisionRequest.decisionRequest(DETAILS));
        assertThat(response.getData()).containsEntry("respondent1OrganisationPolicy",
            Map.of("Organisation", Map.of("OrganisationID", "ORG1234")));
    }

    @Pact(consumer = "civil_service")
    public RequestResponsePact checkApproval(PactDslWithProvider builder) throws Exception {
        return builder.given("A Civil case has an approved change of organisation")
            .uponReceiving("a Civil submitted callback to check notice of change approval")
            .method("POST").path("/noc/check-noc-approval")
            .headers(AUTHORIZATION_HEADER, AUTHORIZATION_TOKEN, SERVICE_AUTHORIZATION_HEADER, SERVICE_AUTH_TOKEN)
            .body(createJsonObject(Map.of("case_details", DETAILS, "event_id", "NOC_REQUEST")), "application/json")
            .willRespondWith().status(200).body(new PactDslJsonBody()
                .stringType("confirmation_header", "Approval Applied")
                .stringType("confirmation_body", "Approval Applied")).toPact();
    }

    @Test
    @PactTestFor(pactMethod = "checkApproval")
    void checksApproval() {
        var request = CallbackRequest.builder().caseDetails(DETAILS).eventId("NOC_REQUEST").build();
        var response = client.checkNocApproval(AUTHORIZATION_TOKEN, SERVICE_AUTH_TOKEN, request);
        assertThat(response.getConfirmationHeader()).isEqualTo("Approval Applied");
        assertThat(response.getConfirmationBody()).isEqualTo("Approval Applied");
    }
}
