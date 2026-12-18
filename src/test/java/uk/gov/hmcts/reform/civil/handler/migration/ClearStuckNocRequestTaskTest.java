package uk.gov.hmcts.reform.civil.handler.migration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import uk.gov.hmcts.reform.ccd.model.ChangeOrganisationApprovalStatus;
import uk.gov.hmcts.reform.ccd.model.Organisation;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.CaseReference;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.model.BusinessProcess;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.noc.ChangeOrganisationRequest;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClearStuckNocRequestTaskTest {

    private static final String CASE_REFERENCE = "1234567890123456";
    private static final String RESPONDENT_ONE_ROLE = "[RESPONDENTSOLICITORONE]";
    private static final String NEW_ORGANISATION = "NEWORG1";
    private static final String OLD_ORGANISATION = "OLDORG1";

    private final ClearStuckNocRequestTask task = new ClearStuckNocRequestTask();
    private final CaseReference caseReference = new CaseReference(CASE_REFERENCE);

    @Test
    void shouldClearPendingRequestAndLeaveOrganisationUnchanged() {
        CaseData caseData = stuckCase();

        CaseData result = task.migrateCaseData(caseData, caseReference);

        assertThat(result.getChangeOrganisationRequestField()).isNull();
        assertThat(result.getRespondent1OrganisationPolicy()).isEqualTo(policy(RESPONDENT_ONE_ROLE, OLD_ORGANISATION));
    }

    @Test
    void shouldClearRequestWhenPartyHasNoOrganisationOrBusinessProcess() {
        CaseData caseData = stuckCase();
        caseData.setRespondent1OrganisationPolicy(
            new OrganisationPolicy().setOrgPolicyCaseAssignedRole(RESPONDENT_ONE_ROLE));
        caseData.setBusinessProcess(null);

        assertThat(task.migrateCaseData(caseData, caseReference).getChangeOrganisationRequestField()).isNull();
    }

    @Test
    void shouldClearRequestWhenOrganisationOnlyActsForAnotherParty() {
        CaseData caseData = stuckCase();
        caseData.setRespondent2OrganisationPolicy(policy("[RESPONDENTSOLICITORTWO]", NEW_ORGANISATION));

        assertThat(task.migrateCaseData(caseData, caseReference).getChangeOrganisationRequestField()).isNull();
    }

    @Test
    void shouldStopWhenThereIsNoRequest() {
        CaseData caseData = stuckCase();
        caseData.setChangeOrganisationRequestField(null);

        assertStopped(caseData, "Case 1234567890123456 has no pending notice of change request");
    }

    @Test
    void shouldStopWhenRequestHasNoCaseRole() {
        CaseData caseData = stuckCase();
        caseData.setChangeOrganisationRequestField(new ChangeOrganisationRequest());

        assertStopped(caseData, "Case 1234567890123456 has no pending notice of change request");
    }

    @Test
    void shouldStopWhenRequestHasNoOrganisationToAdd() {
        CaseData caseData = stuckCase();
        caseData.getChangeOrganisationRequestField().setOrganisationToAdd(null);

        assertStopped(caseData, "Case 1234567890123456 notice of change request has no organisation to add");
    }

    @Test
    void shouldStopWhenNoticeOfChangeWasAlreadyApplied() {
        CaseData caseData = stuckCase();
        caseData.setRespondent1OrganisationPolicy(policy(RESPONDENT_ONE_ROLE, NEW_ORGANISATION));

        assertStopped(caseData, "Case 1234567890123456 notice of change has already been applied");
        assertThat(caseData.getChangeOrganisationRequestField()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(value = BusinessProcessStatus.class, names = "FINISHED", mode = EnumSource.Mode.EXCLUDE)
    void shouldStopWhenBusinessProcessIsInProgress(BusinessProcessStatus status) {
        CaseData caseData = stuckCase();
        caseData.setBusinessProcess(new BusinessProcess().setStatus(status));

        assertStopped(caseData, "Case 1234567890123456 has a business process in progress");
        assertThat(caseData.getChangeOrganisationRequestField()).isNotNull();
    }

    @Test
    void shouldRejectMissingInput() {
        CaseData caseData = stuckCase();
        CaseReference emptyReference = new CaseReference();

        assertThatThrownBy(() -> task.migrateCaseData(null, caseReference))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> task.migrateCaseData(caseData, null))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> task.migrateCaseData(caseData, emptyReference))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldDescribeTaskAndSendExplicitNull() {
        assertThat(task.getTaskName()).isEqualTo("ClearStuckNocRequestTask");
        assertThat(task.getEventSummary()).isEqualTo("Clear stuck notice of change request");
        assertThat(task.getEventDescription())
            .isEqualTo("This task clears a notice of change request that was not approved, so it can be submitted again.");
        assertThat(task.getFieldsToNullify()).containsExactly("changeOrganisationRequestField");
    }

    private void assertStopped(CaseData caseData, String message) {
        assertThatThrownBy(() -> task.migrateCaseData(caseData, caseReference))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage(message);
    }

    private static CaseData stuckCase() {
        ChangeOrganisationRequest request = new ChangeOrganisationRequest();
        request.setCaseRoleId(new DynamicList().setValue(
            DynamicListElement.dynamicElementFromCode(RESPONDENT_ONE_ROLE, RESPONDENT_ONE_ROLE)));
        request.setOrganisationToAdd(new Organisation().setOrganisationID(NEW_ORGANISATION));
        request.setRequestTimestamp(LocalDateTime.of(2026, 1, 2, 3, 4));
        request.setApprovalStatus(ChangeOrganisationApprovalStatus.APPROVED);

        CaseData caseData = CaseData.builder().build();
        caseData.setChangeOrganisationRequestField(request);
        caseData.setRespondent1OrganisationPolicy(policy(RESPONDENT_ONE_ROLE, OLD_ORGANISATION));
        caseData.setBusinessProcess(new BusinessProcess().setStatus(BusinessProcessStatus.FINISHED));
        return caseData;
    }

    private static OrganisationPolicy policy(String role, String organisationId) {
        return new OrganisationPolicy()
            .setOrgPolicyCaseAssignedRole(role)
            .setOrganisation(new Organisation().setOrganisationID(organisationId));
    }
}
