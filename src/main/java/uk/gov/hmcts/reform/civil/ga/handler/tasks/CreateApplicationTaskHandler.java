package uk.gov.hmcts.reform.civil.ga.handler.tasks;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.StringUtils;
import org.camunda.bpm.client.task.ExternalTask;
import org.camunda.bpm.engine.variable.VariableMap;
import org.camunda.bpm.engine.variable.Variables;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.client.model.StartEventResponse;
import uk.gov.hmcts.reform.civil.callback.CaseEvent;
import uk.gov.hmcts.reform.civil.enums.BusinessProcessStatus;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.exceptions.NotRetryableException;
import uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.ga.service.GaCoreCaseDataService;
import uk.gov.hmcts.reform.civil.handler.tasks.BaseExternalTaskHandler;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.genapplication.CaseLink;
import uk.gov.hmcts.reform.civil.model.ExternalTaskData;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.model.genapplication.GADetailsRespondentSol;
import uk.gov.hmcts.reform.civil.model.genapplication.GeneralApplication;
import uk.gov.hmcts.reform.civil.model.genapplication.GARespondentOrderAgreement;
import uk.gov.hmcts.reform.civil.model.genapplication.GeneralApplicationsDetails;
import uk.gov.hmcts.reform.civil.service.data.ExternalTaskInput;
import uk.gov.hmcts.reform.civil.ga.service.flowstate.GaStateFlowEngine;
import uk.gov.hmcts.reform.civil.ga.utils.DocUploadUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.google.common.collect.Lists.newArrayList;
import static java.util.Optional.ofNullable;
import static uk.gov.hmcts.reform.civil.enums.CaseState.PENDING_APPLICATION_ISSUED;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;
import static uk.gov.hmcts.reform.civil.ga.utils.OrgPolicyUtils.getRespondent1SolicitorOrgId;
import static uk.gov.hmcts.reform.civil.ga.utils.OrgPolicyUtils.getRespondent2SolicitorOrgId;
import uk.gov.hmcts.reform.civil.config.properties.EventProperties;
import uk.gov.hmcts.reform.civil.service.ExternalTaskCompletionService;

@Component
public class CreateApplicationTaskHandler extends BaseExternalTaskHandler {

    private static final String GENERAL_APPLICATION_CASE_ID = "generalApplicationCaseId";
    private static final List<String> BILINGUAL_TYPES = Arrays.asList("BOTH", "WELSH");
    private final GaCoreCaseDataService coreCaseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final ObjectMapper mapper;
    private final GaStateFlowEngine stateFlowEngine;

    public CreateApplicationTaskHandler(
        ExternalTaskCompletionService externalTaskCompletionService,
        EventProperties eventProperties,
        GaCoreCaseDataService coreCaseDataService,
        CaseDetailsConverter caseDetailsConverter,
        ObjectMapper mapper,
        GaStateFlowEngine stateFlowEngine
    ) {
        super(externalTaskCompletionService, eventProperties);
        this.coreCaseDataService = coreCaseDataService;
        this.caseDetailsConverter = caseDetailsConverter;
        this.mapper = mapper;
        this.stateFlowEngine = stateFlowEngine;
    }

    @Override
    public ExternalTaskData handleTask(ExternalTask externalTask) {
        ExternalTaskInput variables = mapper.convertValue(externalTask.getAllVariables(), ExternalTaskInput.class);
        String caseId = variables.getCaseId();
        log.info("Starting CreateApplicationTaskHandler for case ID: {}", caseId);

        StartEventResponse startEventResponse = coreCaseDataService.startUpdate(caseId, variables.getCaseEvent());
        log.debug("Started event update for case ID: {}, event token: {}", caseId, startEventResponse.getToken());
        GeneralApplicationCaseData caseData = caseDetailsConverter.toGeneralApplicationCaseData(startEventResponse.getCaseDetails());
        var generalApplications = caseData.getGeneralApplications();
        // The application records the ID of the called GA_StartBusinessProcess instance.
        String applicationProcessInstanceId = StringUtils.defaultIfBlank(
            variables.getGeneralApplicationProcessInstanceId(), externalTask.getProcessInstanceId());
        var matchingApplications = ofNullable(generalApplications).orElse(List.of()).stream()
            .filter(Objects::nonNull)
            .filter(application -> application.getValue() != null
                && application.getValue().getBusinessProcess() != null
                && applicationProcessInstanceId != null
                && applicationProcessInstanceId.equals(application.getValue().getBusinessProcess().getProcessInstanceId()))
            .toList();
        if (matchingApplications.size() != 1) {
            throw new NotRetryableException("Expected one general application for parent case " + caseId
                + ", process instance " + externalTask.getProcessInstanceId() + "; found " + matchingApplications.size());
        }
        var selectedApplication = matchingApplications.get(0);
        log.info("Selected general application element ID: {} for case ID: {}, process instance ID: {}",
                 selectedApplication.getId(), caseId, externalTask.getProcessInstanceId());
        GeneralApplication generalApplication = selectedApplication.getValue();
        GeneralApplicationCaseData generalAppCaseData;
        if (generalApplication.getBusinessProcess().getStatus() == BusinessProcessStatus.FINISHED
            && generalApplication.getCaseLink() != null
            && StringUtils.isNotBlank(generalApplication.getCaseLink().getCaseReference())) {
            generalAppCaseData = new GeneralApplicationCaseData()
                .ccdCaseReference(Long.valueOf(generalApplication.getCaseLink().getCaseReference())).build();
            return new ExternalTaskData().setParentCaseData(caseData)
                .setUpdateGeneralApplicationCaseData(generalAppCaseData);
        }
        if (generalApplication.getBusinessProcess().getStatus() != BusinessProcessStatus.STARTED) {
            throw new NotRetryableException("General application cannot be created or recovered for parent case "
                + caseId + ", process instance " + externalTask.getProcessInstanceId());
        }
        boolean claimantBilingual = BILINGUAL_TYPES.contains(caseData.getClaimantBilingualLanguagePreference());
        boolean defendantBilingual = caseData.getRespondent1LiPResponse() != null
            && BILINGUAL_TYPES.contains(caseData.getRespondent1LiPResponse().getRespondent1ResponseLanguage());
        generalAppCaseData = createGeneralApplicationCase(
            caseId,
            generalApplication,
            claimantBilingual,
            defendantBilingual,
            caseData.getRespondent2SameLegalRepresentative() == YES ? YES : NO
        );
        updateParentCaseGeneralApplication(variables, generalApplication, generalAppCaseData);
        caseData = withoutNoticeNoConsent(generalApplication, caseData, generalAppCaseData);

        var parentCaseData = coreCaseDataService.submitUpdate(caseId,
                                                              coreCaseDataService.caseDataContentFromStartEventResponse(
                                                                  startEventResponse,
                                                                  caseData.toMap(mapper)));
        return new ExternalTaskData()
            .setParentCaseData(parentCaseData)
            .setUpdateGeneralApplicationCaseData(generalAppCaseData);
    }

    @Override
    public int getMaxAttempts() {
        return 1;
    }

    private GeneralApplicationCaseData withoutNoticeNoConsent(GeneralApplication generalApplication,
                                                              GeneralApplicationCaseData caseData,
                                                              GeneralApplicationCaseData generalAppCaseData) {

        /*
         * Add the case to applicant solicitor collection if parent claimant is applicant
         * Hide the case if parent claimant isn't GA applicant and initiate without notice application
         * */
        var applications = ofNullable(caseData.getClaimantGaAppDetails()).orElse(newArrayList());

        if (generalApplication.getParentClaimantIsApplicant().equals(YES)) {
            applications = addApplication(
                buildApplication(generalApplication, generalAppCaseData),
                caseData.getClaimantGaAppDetails()
            );
        }

        /*
         * Add the GA in respondent one collection if he/she initiate without notice application.
         * */

        var respondentSpecficGADetails =
            ofNullable(caseData.getRespondentSolGaAppDetails()).orElse(newArrayList());

        if (generalApplication.getGeneralAppApplnSolicitor() != null
            && generalApplication.getGeneralAppApplnSolicitor().getOrganisationIdentifier() != null
            && generalApplication.getGeneralAppApplnSolicitor().getOrganisationIdentifier()
            .equals(getRespondent1SolicitorOrgId(caseData))) {

            GADetailsRespondentSol gaDetailsRespondentSol = buildRespApplication(generalApplication, generalAppCaseData);

            if (gaDetailsRespondentSol != null) {
                respondentSpecficGADetails = addRespApplication(
                    gaDetailsRespondentSol, caseData.getRespondentSolGaAppDetails());
            }
        }

        /*
         * Add the GA in respondent one collection if he/she initiate without notice application, and he is Lip.
         * */

        var respondentTwoSpecficGADetails =
            ofNullable(caseData.getRespondentSolTwoGaAppDetails()).orElse(newArrayList());
        if (generalApplication.getGeneralAppApplnSolicitor() != null
            && generalApplication.getParentClaimantIsApplicant().equals(NO)
            && Objects.nonNull(generalApplication.getIsGaApplicantLip())
            && generalApplication.getIsGaApplicantLip().equals(YES)) {

            GADetailsRespondentSol gaDetailsRespondentSol = buildRespApplication(generalApplication, generalAppCaseData);

            if (gaDetailsRespondentSol != null) {
                respondentSpecficGADetails = addRespApplication(
                    gaDetailsRespondentSol, caseData.getRespondentSolGaAppDetails());
            }
        }

        /*
         * Add the GA in respondent two collection if he/she initiate without notice application.
         * */
        if (YES.equals(generalApplication.getIsMultiParty()) && NO.equals(caseData.getAddApplicant2())
            && NO.equals(caseData.getRespondent2SameLegalRepresentative())
            && generalApplication.getGeneralAppApplnSolicitor().getOrganisationIdentifier()
            .equals(getRespondent2SolicitorOrgId(caseData))) {

            GADetailsRespondentSol gaDetailsRespondentSolTwo = buildRespApplication(
                generalApplication, generalAppCaseData);

            if (gaDetailsRespondentSolTwo != null) {
                respondentTwoSpecficGADetails = addRespApplication(
                    gaDetailsRespondentSolTwo, caseData.getRespondentSolTwoGaAppDetails());
            }
        }

        return caseData.copy()
            .claimantGaAppDetails(applications)
            .respondentSolGaAppDetails(respondentSpecficGADetails)
            .respondentSolTwoGaAppDetails(respondentTwoSpecficGADetails)
            .build();
    }

    private GeneralApplicationsDetails buildApplication(GeneralApplication generalApplication,
                                                        GeneralApplicationCaseData generalAppCaseData) {
        List<GeneralApplicationTypes> types = generalApplication.getGeneralAppType().getTypes();
        String collect = types.stream().map(GeneralApplicationTypes::getDisplayedValue)
            .collect(Collectors.joining(", "));
        GeneralApplicationsDetails gaDetails = new GeneralApplicationsDetails()
            .setGeneralApplicationType(collect)
            .setGeneralAppSubmittedDateGAspec(generalApplication.getGeneralAppSubmittedDateGAspec())
            .setCaseLink(new CaseLink(String.valueOf(generalAppCaseData.getCcdCaseReference())))
            .setCaseState(PENDING_APPLICATION_ISSUED.getDisplayedValue());

        gaDetails.setParentClaimantIsApplicant(generalApplication.getParentClaimantIsApplicant());
        return gaDetails;
    }

    private GADetailsRespondentSol buildRespApplication(GeneralApplication generalApplication,
                                                        GeneralApplicationCaseData generalAppCaseData) {
        List<GeneralApplicationTypes> types = generalApplication.getGeneralAppType().getTypes();
        String collect = types.stream().map(GeneralApplicationTypes::getDisplayedValue)
            .collect(Collectors.joining(", "));

        GADetailsRespondentSol gaRespondentDetails = new GADetailsRespondentSol()
            .setGeneralApplicationType(collect)
            .setGeneralAppSubmittedDateGAspec(generalApplication.getGeneralAppSubmittedDateGAspec())
            .setCaseLink(new CaseLink(String.valueOf(generalAppCaseData.getCcdCaseReference())))
            .setCaseState(PENDING_APPLICATION_ISSUED.getDisplayedValue());

        gaRespondentDetails.setParentClaimantIsApplicant(generalApplication.getParentClaimantIsApplicant());
        return gaRespondentDetails;
    }

    private List<Element<GeneralApplicationsDetails>> addApplication(GeneralApplicationsDetails application,
                                                                     List<Element<GeneralApplicationsDetails>>
                                                                         claimantGaAppDetails) {
        List<Element<GeneralApplicationsDetails>> newApplication = ofNullable(claimantGaAppDetails)
            .orElse(newArrayList());
        newApplication.add(element(application));
        return newApplication;
    }

    private List<Element<GADetailsRespondentSol>> addRespApplication(GADetailsRespondentSol application,
                                                                     List<Element<GADetailsRespondentSol>>
                                                                         respondentSpecficGADetails) {
        List<Element<GADetailsRespondentSol>> newApplication = ofNullable(respondentSpecficGADetails)
            .orElse(newArrayList());
        newApplication.add(element(application));
        return newApplication;
    }

    private void updateParentCaseGeneralApplication(ExternalTaskInput variables,
                                                    GeneralApplication generalApplication,
                                                    GeneralApplicationCaseData generalAppCaseData) {
        generalApplication.getBusinessProcess().setStatus(BusinessProcessStatus.FINISHED);
        if (Objects.nonNull(generalApplication.getGeneralAppEvidenceDocument())) {
            generalApplication.getGeneralAppEvidenceDocument().clear();
        }
        generalApplication.setGeneralAppN245FormUpload(null);
        generalApplication.getBusinessProcess().setCamundaEvent(variables.getCaseEvent().name());
        if (generalAppCaseData != null && generalAppCaseData.getCcdCaseReference() != null) {
            generalApplication.setCaseLink(new CaseLink(String.valueOf(
                generalAppCaseData.getCcdCaseReference())));
        }
    }

    private GeneralApplicationCaseData createGeneralApplicationCase(String caseId, GeneralApplication generalApplication,
                                                                    boolean claimantBilingual, boolean defendantBilingual,
                                                                    YesOrNo useSameSolicitorResponseWording) {
        Map<String, Object> map = generalApplication.toMap(mapper);
        map.put("isDocumentVisible", checkVisibility(generalApplication));
        map.put("generalAppNotificationDeadlineDate", generalApplication.getGeneralAppDateDeadline());
        map.put("applicationTypes", String.join(", ", getTypesString(generalApplication)));
        map.put("parentCaseReference", caseId);
        if (YES.equals(useSameSolicitorResponseWording)) {
            map.put("useSameSolicitorResponseWording", YES);
        }
        if (generalApplication.getGeneralAppType().getTypes().contains(GeneralApplicationTypes.VARY_PAYMENT_TERMS_OF_JUDGMENT)) {
            map.put("varyPaymentTermsResponseWording", YES);
        }
        List<Element<CaseDocument>> addlDoc =
            DocUploadUtils.prepareDocuments(
                generalApplication.getGeneralAppEvidenceDocument(),
                DocUploadUtils.APPLICANT, CaseEvent.INITIATE_GENERAL_APPLICATION
            );
        if (Objects.nonNull(addlDoc)) {
            map.put("gaAddlDoc", addlDoc);
            map.put("gaAddlDocStaff", addlDoc);
            map.put("gaAddlDocClaimant", addlDoc);
            map.put("generalAppEvidenceDocument", null);
        }
        if (claimantBilingual) {
            if (generalApplication.getParentClaimantIsApplicant() == YES) {
                map.put("applicantBilingualLanguagePreference", YES);
            } else {
                map.put("respondentBilingualLanguagePreference", YES);
            }
        }
        if (defendantBilingual) {
            if (generalApplication.getParentClaimantIsApplicant() == YES) {
                map.put("respondentBilingualLanguagePreference", YES);
            } else {
                map.put("applicantBilingualLanguagePreference", YES);
            }
        }

        return coreCaseDataService.createGeneralAppCase(removeGeneralAppFeeToPayInTextField(map));
    }

    private Map<String, Object> removeGeneralAppFeeToPayInTextField(Map<String, Object> map) {
        if (map.get("generalAppPBADetails") instanceof Map<?, ?> generalAppPBADetailsMap) {
            generalAppPBADetailsMap.remove("generalAppFeeToPayInText");
        }
        return map;
    }

    private String getTypesString(final GeneralApplication generalApplication) {
        List<String> types = generalApplication.getGeneralAppType()
            .getTypes().stream().map(GeneralApplicationTypes::getDisplayedValue).toList();
        return String.join(", ", types);
    }

    private YesOrNo checkVisibility(GeneralApplication generalApplication) {
        YesOrNo hasAgreed = ofNullable(generalApplication.getGeneralAppRespondentAgreement())
            .map(GARespondentOrderAgreement::getHasAgreed).orElse(null);
        if (hasAgreed == null) {
            return NO;
        }

        /*
         * Respondent Agreement is No and without notice application.
         * Application should be visible to solicitor who initiates the ga
         * */
        if ((NO.equals(hasAgreed)
            && ofNullable(generalApplication.getGeneralAppInformOtherParty()).isPresent()
            && NO.equals(generalApplication.getGeneralAppInformOtherParty().getIsWithNotice()))) {
            return NO;
        }
        /*
         * Respondent Agreement is NO and with notice.
         * Application should be visible to all solicitors
         * Consent order should be visible to all solicitors
         * */
        if ((NO.equals(hasAgreed)
            && ofNullable(generalApplication.getGeneralAppInformOtherParty()).isPresent()
            && YES.equals(generalApplication.getGeneralAppInformOtherParty().getIsWithNotice()))
            || YES.equals(hasAgreed)) {
            return YES;
        }

        /* Urgent Application */

        if (generalApplication.getGeneralAppUrgencyRequirement() != null
            && generalApplication.getGeneralAppUrgencyRequirement().getGeneralAppUrgency().equals(YES)) {
            return NO;
        }

        return YES;
    }

    @Override
    public VariableMap getVariableMap(ExternalTaskData externalTaskData) {
        var data = externalTaskData.parentCaseData().orElseThrow();
        VariableMap variables = Variables.createVariables();
        var stateFlow = stateFlowEngine.evaluate(data);
        var stateFlowName = stateFlow.getState().getName();
        var stateFlowFlags = stateFlow.getFlags();
        variables.putValue(FLOW_STATE, stateFlowName);
        variables.putValue(FLOW_FLAGS, stateFlowFlags);
        log.debug("State flow evaluation completed with {} state and {} flags for case ID: {}",
                  stateFlowName, stateFlowFlags, data.getCcdCaseReference());
        var generalAppCaseData = externalTaskData.getUpdateGeneralApplicationCaseData();
        if (generalAppCaseData != null && generalAppCaseData.getCcdCaseReference() != null) {
            variables.putValue(GENERAL_APPLICATION_CASE_ID, generalAppCaseData.getCcdCaseReference());
            log.info("Added general application case ID to variables: {}", generalAppCaseData.getCcdCaseReference());
        }
        return variables;
    }
}
