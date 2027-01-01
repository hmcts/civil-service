package uk.gov.hmcts.reform.civil.handler.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.model.Organisation;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.CaseReference;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.noc.ChangeOrganisationRequest;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Clears a notice of change request that was saved but never approved, so the solicitor can submit it again.
 *
 * <p>While the request is on the case, every new attempt is rejected with "Ongoing NoC request in progress".
 * The approval is not re-run here because the solicitor's access to the case is granted by the original
 * request, after approval, so approving it later could change the organisation without giving them access.</p>
 *
 * <p>A request that has been applied, or that may still be in progress, is left alone and stops the migration
 * for that case, so it can be checked by hand.</p>
 */
@Slf4j
@Component
public class ClearStuckNocRequestTask extends MigrationTask<CaseReference> {

    private static final String CHANGE_ORGANISATION_REQUEST_FIELD = "changeOrganisationRequestField";

    public ClearStuckNocRequestTask() {
        super(CaseReference.class);
    }

    @Override
    protected CaseData migrateCaseData(CaseData caseData, CaseReference caseReference) {
        if (caseData == null || caseReference == null || caseReference.getCaseReference() == null) {
            throw new IllegalArgumentException("CaseData and CaseReference must not be null");
        }

        String caseId = caseReference.getCaseReference();
        ChangeOrganisationRequest request = caseData.getChangeOrganisationRequestField();
        String caseRole = requestedCaseRole(request);
        if (caseRole == null) {
            throw new IllegalStateException("Case " + caseId + " has no pending notice of change request");
        }
        if (caseData.getBusinessProcess() != null && !caseData.getBusinessProcess().isFinished()) {
            throw new IllegalStateException("Case " + caseId + " has a business process in progress");
        }
        String organisationToAdd = organisationId(request.getOrganisationToAdd());
        if (organisationToAdd == null) {
            throw new IllegalStateException("Case " + caseId + " notice of change request has no organisation to add");
        }
        if (isAlreadyApplied(caseData, caseRole, organisationToAdd)) {
            throw new IllegalStateException("Case " + caseId + " notice of change has already been applied");
        }

        log.info("Clearing notice of change request on case {} (role: {}, organisation to add: {}, requested: {}, "
                     + "approval status: {})",
                 caseId, caseRole, organisationToAdd, request.getRequestTimestamp(), request.getApprovalStatus());
        caseData.setChangeOrganisationRequestField(null);
        return caseData;
    }

    private static String requestedCaseRole(ChangeOrganisationRequest request) {
        return Optional.ofNullable(request)
            .map(ChangeOrganisationRequest::getCaseRoleId)
            .map(DynamicList::getValue)
            .map(DynamicListElement::getCode)
            .orElse(null);
    }

    private static boolean isAlreadyApplied(CaseData caseData, String caseRole, String organisationToAdd) {
        return Stream.of(
                Optional.ofNullable(caseData.getApplicant1OrganisationPolicy()),
                Optional.ofNullable(caseData.getApplicant2OrganisationPolicy()),
                Optional.ofNullable(caseData.getRespondent1OrganisationPolicy()),
                Optional.ofNullable(caseData.getRespondent2OrganisationPolicy())
            )
            .flatMap(Optional::stream)
            .filter(policy -> caseRole.equals(policy.getOrgPolicyCaseAssignedRole()))
            .map(OrganisationPolicy::getOrganisation)
            .anyMatch(organisation -> organisationToAdd.equals(organisationId(organisation)));
    }

    private static String organisationId(Organisation organisation) {
        return organisation == null ? null : organisation.getOrganisationID();
    }

    @Override
    protected List<String> getFieldsToNullify() {
        return List.of(CHANGE_ORGANISATION_REQUEST_FIELD);
    }

    @Override
    protected String getEventDescription() {
        return "This task clears a notice of change request that was not approved, so it can be submitted again.";
    }

    @Override
    protected String getEventSummary() {
        return "Clear stuck notice of change request";
    }

    @Override
    protected String getTaskName() {
        return "ClearStuckNocRequestTask";
    }
}
