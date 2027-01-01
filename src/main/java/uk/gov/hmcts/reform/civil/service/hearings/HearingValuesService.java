package uk.gov.hmcts.reform.civil.service.hearings;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseDetails;
import uk.gov.hmcts.reform.civil.config.ManageCaseBaseUrlConfiguration;
import uk.gov.hmcts.reform.civil.config.PaymentsConfiguration;
import uk.gov.hmcts.reform.civil.exceptions.CaseNotFoundException;
import uk.gov.hmcts.reform.civil.exceptions.NotEarlyAdopterCourtException;
import uk.gov.hmcts.reform.civil.helpers.CaseDetailsConverter;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.enums.hearing.PartyType;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.enums.dq.GeneralApplicationTypes;
import uk.gov.hmcts.reform.civil.ga.utils.JudicialDecisionNotificationUtil;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.model.genapplication.GASolicitorDetailsGAspec;
import uk.gov.hmcts.reform.civil.model.hearingvalues.CaseCategoryModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.IndividualDetailsModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.OrganisationDetailsModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.HearingLocationModel;
import uk.gov.hmcts.reform.civil.enums.hearing.HMCLocationType;
import uk.gov.hmcts.reform.civil.enums.hearing.PartyRole;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.hearingvalues.PartyDetailsModel;
import uk.gov.hmcts.reform.civil.model.hearingvalues.ServiceHearingValuesModel;
import uk.gov.hmcts.reform.civil.service.CategoryService;
import uk.gov.hmcts.reform.civil.service.CoreCaseDataService;
import uk.gov.hmcts.reform.civil.service.EarlyAdoptersService;
import uk.gov.hmcts.reform.civil.service.FeatureToggleService;
import uk.gov.hmcts.reform.civil.service.OrganisationService;
import uk.gov.hmcts.reform.civil.utils.CaseFlagsInitialiser;

import static uk.gov.hmcts.reform.civil.callback.CaseEvent.UPDATE_MISSING_FIELDS;
import static uk.gov.hmcts.reform.civil.enums.hearing.PartyRole.CLAIMANT_ROLE;
import static uk.gov.hmcts.reform.civil.enums.hearing.PartyRole.DEFENDANT_ROLE;
import static uk.gov.hmcts.reform.civil.enums.hearing.PartyRole.LEGAL_REP_ROLE;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static java.util.Collections.emptyList;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingsPartyMapper.buildOrganisationPartyObject;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingsPartyMapper.buildIndividualPartyObject;
import static uk.gov.hmcts.reform.civil.helpers.CaseTypeIdentifier.isGeneralApplication;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.CaseFlagsMapper.getCaseFlags;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.CaseFlagsToHearingValueMapper.hasCaseInterpreterRequiredFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getDuration;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getFacilitiesRequired;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingChannels;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingInWelshFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingIsLinkedFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingLocations;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingPriorityType;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingRequester;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingType;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getHearingWindow;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getJudiciary;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getLeadJudgeContractType;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getListingComments;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getNumberOfPhysicalAttendees;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getPanelRequirements;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingDetailsMapper.getPrivateHearingRequiredFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.HearingsPartyMapper.buildPartyObjectForHearingPayload;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ScreenFlowMapper.getScreenFlow;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getAutoListFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseAdditionalSecurityFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseCategories;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseDeepLink;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseManagementLocationCode;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseRestrictedFlag;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getCaseSLAStartDate;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getExternalCaseReference;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getHmctsInternalCaseName;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.ServiceHearingsCaseLevelMapper.getPublicCaseName;
import static uk.gov.hmcts.reform.civil.helpers.hearingsmappings.VocabularyMapper.getVocabulary;
import static uk.gov.hmcts.reform.civil.utils.HmctsServiceIDUtils.getHmctsServiceID;
import static uk.gov.hmcts.reform.civil.utils.PartyUtils.populateDQPartyIds;
import static uk.gov.hmcts.reform.civil.utils.PartyUtils.populateWithPartyIds;
import static uk.gov.hmcts.reform.civil.utils.PartyUtils.populateWitnessAndExpertsPartyIds;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.copyDatesIntoListingTabFields;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.rollUpUnavailabilityDatesForRespondent;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.shouldUpdateApplicant1UnavailableDates;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.shouldUpdateApplicant2UnavailableDates;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.shouldUpdateRespondent1UnavailableDates;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.shouldUpdateRespondent2UnavailableDates;
import static uk.gov.hmcts.reform.civil.utils.UnavailabilityDatesUtils.updateMissingUnavailableDatesForApplicants;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class HearingValuesService {

    private final PaymentsConfiguration paymentsConfiguration;
    private final ManageCaseBaseUrlConfiguration manageCaseBaseUrlConfiguration;
    private final CategoryService categoryService;
    private final CaseCategoriesService caseCategoriesService;
    private final CoreCaseDataService caseDataService;
    private final CaseDetailsConverter caseDetailsConverter;
    private final OrganisationService organisationService;
    private final ObjectMapper mapper;
    private final CaseFlagsInitialiser caseFlagInitialiser;
    private final EarlyAdoptersService earlyAdoptersService;
    private final FeatureToggleService featuretoggleService;

    private static final String GENERAL_APPLICATION_FALLBACK_NAME = "General application";

    public ServiceHearingValuesModel getValues(Long caseId, String authToken) throws Exception {
        log.info("Getting hearing values for case id: {}", caseId);
        CaseDetails caseDetails = retrieveCaseDetails(caseId);
        CaseData caseData = caseDetailsConverter.toCaseData(caseDetails.getData());

        if (isGeneralApplication(caseDetails)) {
            log.info("Case id {} is a general application, using the GA hearing values path", caseId);
            return buildGeneralApplicationHearingValues(
                caseDetailsConverter.toGeneralApplicationCaseData(caseDetails), authToken, caseId);
        }

        populateMissingFields(caseId, caseData);

        log.info("Checking LR v LR for case id: {}", caseId);
        isLrVLr(caseData);
        log.info("Completed LR v LR check for case id: {}", caseId);

        ServiceHearingValuesModel hearingValuesModel = buildHearingValues(caseData, authToken, caseId);
        log.info("Returning hearing values for case id: {}", caseId);
        return hearingValuesModel;
    }

    public ServiceHearingValuesModel getValues(CaseData caseData, String authToken) {
        Long caseReference = caseData.getCcdCaseReference();
        log.info("Building hearing values for supplied case data. case reference: {}", caseReference);
        isLrVLr(caseData);
        ServiceHearingValuesModel hearingValuesModel = buildHearingValues(caseData, authToken, caseReference);
        log.info("Returning hearing values for supplied case data. case reference: {}", caseReference);
        return hearingValuesModel;
    }

    private CaseData retrieveCaseData(long caseId) {
        return caseDetailsConverter.toCaseData(retrieveCaseDetails(caseId).getData());
    }

    private CaseDetails retrieveCaseDetails(long caseId) {
        try {
            return caseDataService.getCase(caseId);
        } catch (Exception ex) {
            log.error(String.format("No case found for %d", caseId));
            throw new CaseNotFoundException();
        }
    }

    private void isEarlyAdopter(CaseData caseData) throws NotEarlyAdopterCourtException {
        if (!earlyAdoptersService.isPartOfHmcLipEarlyAdoptersRollout(caseData)) {
            throw new NotEarlyAdopterCourtException();
        }
    }

    private void isLrVLr(CaseData caseData) {
        if (caseData.isApplicantLiP() || caseData.isRespondent1LiP() || caseData.isRespondent2LiP()) {
            if (!featuretoggleService.isWelshEnabledForMainCase()) {
                isEarlyAdopter(caseData);
            }
        }
    }

    private void populateMissingFields(Long caseId, CaseData caseData) throws Exception {
        boolean partyIdsUpdated = populateMissingPartyIds(caseData);
        boolean unavailableDatesUpdated = populateMissingUnavailableDatesFields(caseData);
        boolean caseFlagsUpdated = initialiseMissingCaseFlags(caseData);

        if (partyIdsUpdated || unavailableDatesUpdated || caseFlagsUpdated) {
            try {
                log.info("Updating missing fields for {} ", caseId);
                caseDataService.triggerEvent(
                    caseId, UPDATE_MISSING_FIELDS, caseData.toMap(mapper));
            } catch (FeignException e) {
                log.error("Updating missing fields failed: {}", e.getMessage(), e);
                throw e;
            }
        }
    }

    /**
     * Tactical solution to updated partyIds if they do not already exist.
     * The partyIds within applicant1 field is checked as that is the very first party field
     * that gets populated during claim creation. If no partyIds exist it's safe to assume there
     * are missing partyIds to populate.
     *
     * @param caseData given case data.
     * @throws FeignException If an error is returned from case data service when triggering the event.
     */
    private boolean populateMissingPartyIds(CaseData caseData) {
        if (caseData.getApplicant1().getPartyID() == null) {
            // Even if party ids creation is released and cases are
            // in an inconsistent state where app/res fields have no party ids
            // and litfriends, witnesses and experts do it's still safe to call populateWithPartyFlags
            // as it was created to not overwrite partyId fields if they exist.
            populateWithPartyIds(caseData);
            populateDQPartyIds(caseData);
            populateWitnessAndExpertsPartyIds(caseData);
            return true;
        }
        return false;
    }

    /**
     * Tactical solution to update unavailable dates with date and event added.
     * First the unavailable dates fields are checked if date added exists before
     * overwriting with the event and date added fields
     *
     * @throws FeignException If an error is returned from case data service when triggering the event.
     */
    private boolean populateMissingUnavailableDatesFields(CaseData caseData) {
        if (shouldUpdateApplicant1UnavailableDates(caseData)
            || shouldUpdateApplicant2UnavailableDates(caseData)
            || shouldUpdateRespondent1UnavailableDates(caseData)
            || shouldUpdateRespondent2UnavailableDates(caseData)) {
            updateMissingUnavailableDatesForApplicants(caseData);
            rollUpUnavailabilityDatesForRespondent(caseData);
            copyDatesIntoListingTabFields(caseData);
            return true;
        }
        return false;
    }

    /**
     * Tactical solution to initialise case flags.
     * First the applicant is checked for the flags field as it's the first one
     * to get initialised on claim creation
     *
     * @throws FeignException If an error is returned from case data service when triggering the event.
     */
    private boolean initialiseMissingCaseFlags(CaseData caseData) {
        if (caseData.getApplicant1().getFlags() == null) {
            caseFlagInitialiser.initialiseMissingCaseFlags(caseData);
            return true;
        }
        return false;
    }

    /**
     * Proof of concept hearing values for a general application (DTSCCI-7333).
     *
     * <p>A GA is a separate CCD case type with its own model. The main case path cannot be
     * reused because it depends on applicant1/respondent1, party ids, unavailable dates, case
     * flags and the LR v LR check, none of which a GA has. This populates what a GA genuinely
     * holds and leaves the rest at the same service wide defaults, so the response shape is
     * valid and HMC can tell us what else it needs.</p>
     */
    private ServiceHearingValuesModel buildGeneralApplicationHearingValues(GeneralApplicationCaseData caseData,
                                                                           String authToken,
                                                                           Long caseIdForDeepLink) {
        String baseUrl = manageCaseBaseUrlConfiguration.getManageCaseBaseUrl();

        CaseData parent = parentCaseData(caseData);

        ServiceHearingValuesModel model = new ServiceHearingValuesModel();
        // The service id belongs to the parent claim, which decides spec or unspec. Not resolved
        // for the PoC; the unspec site id is used so HMC accepts the payload.
        model.setHmctsServiceID(paymentsConfiguration.getSiteId());
        model.setHmctsInternalCaseName(getGeneralApplicationCaseName(caseData));
        model.setPublicCaseName(getGeneralApplicationPartyNames(caseData));
        model.setCaseDeepLink(caseIdForDeepLink != null ? getCaseDeepLink(caseIdForDeepLink, baseUrl) : null);
        // The main case path never populates this. Carrying the parent claim reference here lets HMC
        // see which claim a GA hearing belongs to. See DTSCCI-7333.
        model.setExternalCaseReference(caseData.getParentCaseReference());
        model.setCaseManagementLocationCode(getGeneralApplicationLocationCode(caseData));
        model.setCaseSLAStartDate(getGeneralApplicationSlaStartDate(caseData, parent));
        // The main case sends both the case management location and an explicit COURT hearing
        // location, built from the same base location. The general application path only sent the
        // first, so the request reached HMC with no hearing location at all.
        //
        // On 30 December 2026 a general application at CNBC was listed in List Assist against
        // Northampton Social Security and Child Support Tribunal, which shares St Katherine's
        // House with the Civil National Business Centre. Sending the COURT location is the
        // suspected fix for that and has not been tested: we have confirmed we now send it, not
        // that it changes the venue List Assist picks. If it does not, the epimms mapping is the
        // next thing to look at. See DTSCCI-7333.
        model.setHearingLocations(getGeneralApplicationHearingLocations(caseData));
        // A GA has no allocated track of its own, and case categories are keyed on service id
        // plus track, so they are taken from the parent claim. Confirmed as the right approach
        // by the HMC team. HMC rejects a null here with a bare 400. See DTSCCI-7333.
        model.setCaseCategories(getGeneralApplicationCaseCategories(caseData, authToken));
        model.setCaseRestrictedFlag(getCaseRestrictedFlag());
        model.setCaseAdditionalSecurityFlag(false);
        model.setAutoListFlag(getAutoListFlag());
        model.setHearingType(getHearingType());
        model.setHearingWindow(getHearingWindow());
        model.setDuration(getDuration());
        model.setHearingPriorityType(getHearingPriorityType());
        model.setNumberOfPhysicalAttendees(getNumberOfPhysicalAttendees());
        model.setHearingInWelshFlag(false);
        model.setHearingRequester(getHearingRequester());
        model.setPrivateHearingRequiredFlag(getPrivateHearingRequiredFlag());
        model.setCaseInterpreterRequiredFlag(false);
        model.setPanelRequirements(getPanelRequirements());
        model.setLeadJudgeContractType(getLeadJudgeContractType());
        model.setJudiciary(getJudiciary());
        model.setHearingIsLinkedFlag(getHearingIsLinkedFlag());
        model.setParties(buildGeneralApplicationParties(caseData, parent));
        model.setScreenFlow(getScreenFlow());
        model.setVocabulary(getVocabulary());
        return model;
    }

    /**
     * Case categories for a general application, taken from the parent claim.
     *
     * <p>{@link CaseCategoriesService} keys categories on service id plus allocated track and
     * returns null without a track. A GA has no track, so the parent claim is loaded and its
     * track used. Falls back to an empty list rather than null, which HMC rejects.</p>
     */
    private List<CaseCategoryModel> getGeneralApplicationCaseCategories(GeneralApplicationCaseData caseData,
                                                                        String authToken) {
        String parentReference = caseData.getParentCaseReference();
        if (parentReference == null) {
            log.info("General application has no parent case reference, sending empty case categories");
            return new ArrayList<>();
        }
        try {
            CaseData parentCaseData = retrieveCaseData(Long.parseLong(parentReference));
            return getCaseCategories(parentCaseData, caseCategoriesService, authToken);
        } catch (Exception ex) {
            log.error("Could not load parent case {} for general application case categories: {}",
                      parentReference, ex.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * The case name for a general application, in the same "X v Y" shape the main case uses,
     * with the application types appended so listing staff can see what the hearing is for.
     *
     * <p>A GA has no applicant1/respondent1, but it does carry the party names from the parent
     * claim, so those are used. Falls back to the application types alone if they are absent.</p>
     */
    private String getGeneralApplicationCaseName(GeneralApplicationCaseData caseData) {
        String parties = getGeneralApplicationPartyNames(caseData);
        String types = getGeneralApplicationTypeLabels(caseData);
        if (parties == null) {
            return types == null ? GENERAL_APPLICATION_FALLBACK_NAME : types;
        }
        return types == null ? parties : parties + " (" + types + ")";
    }

    /**
     * The parties on a general application, taken from the parent claim's party names
     * carried on the GA. Returns null when neither side is known.
     */
    private String getGeneralApplicationPartyNames(GeneralApplicationCaseData caseData) {
        String claimant = caseData.getClaimant1PartyName();
        String defendant = caseData.getDefendant1PartyName();
        if (caseData.getDefendant2PartyName() != null) {
            defendant = defendant == null ? caseData.getDefendant2PartyName()
                : defendant + ", " + caseData.getDefendant2PartyName();
        }
        if (claimant == null && defendant == null) {
            return null;
        }
        return (claimant == null ? "" : claimant) + " v " + (defendant == null ? "" : defendant);
    }

    /**
     * The application types as readable labels rather than raw enum constants, so
     * "STRIKE_OUT" reads as "Strike out" on the hearing screens.
     */
    private String getGeneralApplicationTypeLabels(GeneralApplicationCaseData caseData) {
        if (caseData.getGeneralAppType() == null || caseData.getGeneralAppType().getTypes() == null
            || caseData.getGeneralAppType().getTypes().isEmpty()) {
            return null;
        }
        return caseData.getGeneralAppType().getTypes().stream()
            .map(GeneralApplicationTypes::getDisplayedValue)
            .collect(Collectors.joining(", "));
    }

    private List<HearingLocationModel> getGeneralApplicationHearingLocations(GeneralApplicationCaseData caseData) {
        String locationId = getGeneralApplicationLocationCode(caseData);
        if (locationId == null) {
            return emptyList();
        }
        HearingLocationModel location = new HearingLocationModel();
        location.setLocationId(locationId);
        location.setLocationType(HMCLocationType.COURT);
        return List.of(location);
    }

    private String getGeneralApplicationLocationCode(GeneralApplicationCaseData caseData) {
        return caseData.getCaseManagementLocation() != null
            ? caseData.getCaseManagementLocation().getBaseLocation()
            : null;
    }

    /**
     * Builds the hearing parties from the application's solicitors.
     *
     * <p>A general application has no {@code applicant1} or {@code respondent1}, which is why the
     * main case path threw a NullPointerException in {@code populateMissingPartyIds} before this
     * branch existed. The solicitors are used because they are structured party records carrying
     * an id, an organisation and an email, where the litigants appear on a general application
     * only as the bare name strings {@code claimant1PartyName} and {@code defendant1PartyName}.</p>
     *
     * <p><strong>This is a proof of concept choice, not a rule anyone has confirmed.</strong> It
     * was made to produce a well formed payload so HMC could tell us what else it needed. It has a
     * visible consequence: the main case sends the litigants as parties and their representatives
     * separately under {@code PartyRole.LEGAL_REP_ROLE}, so sending solicitors in the litigant
     * roles leaves List Assist with no representation to show and every participant reads as self
     * represented. Whether HMC should receive the litigants, the solicitors, or both is open on
     * DTSCCI-7415 and has been asked twice by the business without an answer.</p>
     */
    /**
     * The parent claim, or null if it cannot be loaded. Only the parent carries structured
     * {@code Party} objects with a party type; a general application holds litigant names only.
     */
    private CaseData parentCaseData(GeneralApplicationCaseData caseData) {
        String parentReference = caseData.getParentCaseReference();
        if (parentReference == null) {
            return null;
        }
        try {
            return retrieveCaseData(Long.parseLong(parentReference));
        } catch (Exception e) {
            log.error("Could not load parent claim {} for general application {}, sending the "
                          + "application's own parties only", parentReference,
                      caseData.getCcdCaseReference(), e);
            return null;
        }
    }

    /**
     * The SLA start date for a general application hearing.
     *
     * <p>HMC rejects the hearing request outright without this: {@code caseSLAStartDate} is
     * {@code @NotNull} on its {@code CaseDetails}, the rejection is a bean validation failure
     * handled by controller advice, and neither HMC nor ExUI logs a reason, so the only symptom is
     * ExUI's generic "temporary system issue". Verified on demo on 31 December 2026, where it was
     * the single required field the general application payload was missing.</p>
     *
     * <p>The parent claim's own SLA date is used, so the application reports the same start date
     * HMC already holds for the claim. {@code mainCaseSubmittedDate} is the fallback, being the
     * parent's submitted date copied onto the application when it is created.</p>
     *
     * <p>Whether an application's SLA should run from the claim or from the application itself is a
     * policy question this PoC does not settle. Matching the parent is the conservative choice but
     * may be wrong for reporting. See DTSCCI-7333.</p>
     */
    private String getGeneralApplicationSlaStartDate(GeneralApplicationCaseData caseData, CaseData parent) {
        if (parent != null && (parent.getIssueDate() != null || parent.getSubmittedDate() != null)) {
            return getCaseSLAStartDate(parent);
        }
        if (caseData.getMainCaseSubmittedDate() != null) {
            return caseData.getMainCaseSubmittedDate().toLocalDate().toString();
        }
        log.error("No SLA start date available for general application {}, HMC will reject the "
                      + "hearing request", caseData.getCcdCaseReference());
        return null;
    }

    private List<PartyDetailsModel> buildGeneralApplicationParties(GeneralApplicationCaseData caseData,
                                                                    CaseData parent) {

        List<PartyDetailsModel> parties = new ArrayList<>();

        // The litigants are the parties to the hearing. The solicitors are their representatives,
        // which is what the main case does in HearingsPartyMapper and what the general
        // application's own manual notice does in GaHearingFormGenerator, where the litigants are
        // named and the solicitors appear as references against them. Sending solicitors in the
        // litigant roles left List Assist with no representation to show and every participant
        // reading as self represented. See DTSCCI-7415 and docs/ga-hearing-request-mapping.md.
        boolean applicantIsClaimant = YES.equals(caseData.getParentClaimantIsApplicant());
        addLitigantParty(parties,
            parent == null ? null : (applicantIsClaimant ? parent.getApplicant1() : parent.getRespondent1()),
            applicantIsClaimant ? CLAIMANT_ROLE : DEFENDANT_ROLE);

        if (caseData.getGeneralAppApplnSolicitor() != null) {
            parties.addAll(toGeneralApplicationParties(caseData.getGeneralAppApplnSolicitor(),
                                                       LEGAL_REP_ROLE.getPartyRoleValue()));
        }
        if (!isWithNoticeOrConsent(caseData)) {
            log.info("General application {} is without notice, respondent solicitors are not sent to HMC",
                     caseData.getCcdCaseReference());
            return parties;
        }
        // The application is with notice or agreed, so the other side is on the hearing too.
        addLitigantParty(parties,
            parent == null ? null : (applicantIsClaimant ? parent.getRespondent1() : parent.getApplicant1()),
            applicantIsClaimant ? DEFENDANT_ROLE : CLAIMANT_ROLE);

        if (caseData.getGeneralAppRespondentSolicitors() != null) {
            caseData.getGeneralAppRespondentSolicitors().stream()
                .filter(Objects::nonNull)
                .map(Element::getValue)
                .filter(Objects::nonNull)
                .forEach(solicitor -> parties.addAll(
                    toGeneralApplicationParties(solicitor, LEGAL_REP_ROLE.getPartyRoleValue())));
        }
        return parties;
    }

    /**
     * Whether the respondent may be told about this application.
     *
     * <p>A general application can be made without notice, meaning the other side is not told.
     * Sending their details to HMC would put them on the hearing and potentially on the notice,
     * so respondent parties are only included when the application is with notice or by consent.
     * Uses the same predicate as the rest of the GA code, which also accounts for a judge
     * uncloaking an application after the event. See DTSCCI-7333.</p>
     */
    private boolean isWithNoticeOrConsent(GeneralApplicationCaseData caseData) {
        return JudicialDecisionNotificationUtil.isWithNotice(caseData)
            || YesOrNo.YES.equals(caseData.getGeneralAppConsentOrder());
    }

    /**
     * Build the hearing parties for one general application solicitor.
     *
     * <p>Each solicitor contributes two entries, which is what the main case mapper does and what
     * ExUI expects. The organisation carries the CFT organisation id that HMC uses to identify the
     * firm. The individual is the person who attends: ExUI's participant attendance page lists
     * individuals only, so without one the page renders no participants at all and the hearing
     * request describes a hearing nobody attends. See DTSCCI-7333.</p>
     */
    /**
     * Adds a litigant from the parent claim as a hearing party.
     *
     * <p>Built from the parent's {@code Party} rather than the general application's own
     * {@code claimant1PartyName}, because only the parent carries the party type. A general
     * application holds litigants as bare name strings, and guessing individual or organisation
     * from a name is not possible: "Test Inc" is a company and would be sent as a person.</p>
     *
     * <p>Individual and sole trader become an individual party, everything else an organisation,
     * matching {@code HearingsPartyMapper.getDetailsForPartyObject} on the main case.</p>
     */
    private void addLitigantParty(List<PartyDetailsModel> parties, Party party, PartyRole role) {
        if (party == null || party.getPartyName() == null || party.getPartyName().isBlank()) {
            return;
        }
        if (Party.Type.INDIVIDUAL.equals(party.getType())
            || Party.Type.SOLE_TRADER.equals(party.getType())) {
            String firstName = party.getIndividualFirstName() == null
                ? party.getSoleTraderFirstName() : party.getIndividualFirstName();
            String lastName = party.getIndividualLastName() == null
                ? party.getSoleTraderLastName() : party.getIndividualLastName();
            parties.add(buildIndividualPartyObject(
                party.getPartyID(), firstName, lastName, party.getPartyName(),
                role.getPartyRoleValue(), party.getPartyEmail(), party.getPartyPhone(),
                party.getFlags(), emptyList()));
        } else {
            parties.add(buildOrganisationPartyObject(
                party.getPartyID(), party.getPartyName(), role.getPartyRoleValue(),
                null, emptyList()));
        }
    }

    private List<PartyDetailsModel> toGeneralApplicationParties(GASolicitorDetailsGAspec solicitor,
                                                                String partyRole) {
        List<PartyDetailsModel> parties = new ArrayList<>();

        // A representative we cannot name is not worth sending. This used to fall back to the
        // solicitor's email, which reached List Assist as the participant name. A nameless party
        // would be no better, so the solicitor is left out and the litigant still appears.
        // DTSCCI-7415.
        if (generalApplicationPartyName(solicitor) == null) {
            log.info("Solicitor {} has no name, leaving them off the hearing parties",
                     solicitor.getId());
            return parties;
        }

        parties.add(toOrganisationParty(solicitor, partyRole));
        PartyDetailsModel individual = toIndividualParty(solicitor, partyRole);
        if (individual != null) {
            parties.add(individual);
        }
        return parties;
    }

    private PartyDetailsModel toOrganisationParty(GASolicitorDetailsGAspec solicitor, String partyRole) {
        PartyDetailsModel party = new PartyDetailsModel();
        party.setPartyID(solicitor.getId());
        party.setPartyType(PartyType.ORG);
        party.setPartyName(generalApplicationPartyName(solicitor));
        party.setPartyRole(partyRole);
        OrganisationDetailsModel organisation = new OrganisationDetailsModel();
        organisation.setOrganisationType(PartyType.ORG.getLabel());
        organisation.setCftOrganisationID(solicitor.getOrganisationIdentifier());
        organisation.setName(generalApplicationPartyName(solicitor));
        party.setOrganisationDetails(organisation);
        return party;
    }

    /**
     * The person attending for this solicitor. Returns null when the application carries no name for
     * them, because an individual with no name is worse on a hearing request than none at all.
     */
    private PartyDetailsModel toIndividualParty(GASolicitorDetailsGAspec solicitor, String partyRole) {
        String forename = solicitor.getForename() != null ? solicitor.getForename().trim() : "";
        String surname = Objects.requireNonNullElse(solicitor.getSurname(), Optional.<String>empty())
            .orElse("").trim();
        if (forename.isEmpty() && surname.isEmpty()) {
            log.info("General application solicitor {} has no name, no individual party is sent to HMC",
                     solicitor.getId());
            return null;
        }

        IndividualDetailsModel individualDetails = new IndividualDetailsModel();
        individualDetails.setFirstName(forename);
        individualDetails.setLastName(surname);
        individualDetails.setHearingChannelEmail(solicitor.getEmail() == null
                                                     ? emptyList() : List.of(solicitor.getEmail()));
        individualDetails.setHearingChannelPhone(emptyList());
        individualDetails.setRelatedParties(emptyList());

        PartyDetailsModel party = new PartyDetailsModel();
        // HMC requires a distinct id per party, and the solicitor id is already used by the
        // organisation entry above.
        party.setPartyID(individualPartyId(solicitor.getId()));
        party.setPartyType(PartyType.IND);
        party.setPartyName((forename + " " + surname).trim());
        party.setPartyRole(partyRole);
        party.setIndividualDetails(individualDetails);
        return party;
    }

    /**
     * HMC party ids are capped at 40 characters, so derive rather than append.
     */
    private String individualPartyId(String solicitorId) {
        if (solicitorId == null) {
            return null;
        }
        String derived = "IND-" + solicitorId;
        return derived.length() <= 40 ? derived : derived.substring(0, 40);
    }

    private String generalApplicationPartyName(GASolicitorDetailsGAspec solicitor) {
        String forename = solicitor.getForename() != null ? solicitor.getForename() : "";
        // The surname field is a bare Optional with a no-args constructor behind it, so the
        // Optional itself can be null when CCD omits the property. requireNonNullElse keeps that
        // safe without null-checking an Optional, which Sonar reports as a bug.
        String surname = Objects.requireNonNullElse(solicitor.getSurname(), Optional.<String>empty())
            .orElse("");
        String name = (forename + " " + surname).trim();
        // Never fall back to the email address. It was reaching List Assist as the participant
        // name, which is how the respondent appeared there on 30 December 2026. DTSCCI-7415.
        return name.isEmpty() ? null : name;
    }

    private ServiceHearingValuesModel buildHearingValues(CaseData caseData, String authToken, Long caseIdForDeepLink) {
        String baseUrl = manageCaseBaseUrlConfiguration.getManageCaseBaseUrl();
        String hmctsServiceID = getHmctsServiceID(caseData, paymentsConfiguration);

        ServiceHearingValuesModel serviceHearingValuesModel = new ServiceHearingValuesModel();
        serviceHearingValuesModel.setHmctsServiceID(hmctsServiceID);
        serviceHearingValuesModel.setHmctsInternalCaseName(getHmctsInternalCaseName(caseData));
        serviceHearingValuesModel.setPublicCaseName(getPublicCaseName(caseData));
        serviceHearingValuesModel.setCaseAdditionalSecurityFlag(getCaseAdditionalSecurityFlag(caseData));
        serviceHearingValuesModel.setCaseCategories(getCaseCategories(caseData, caseCategoriesService, authToken));
        serviceHearingValuesModel.setCaseDeepLink(caseIdForDeepLink != null ? getCaseDeepLink(caseIdForDeepLink, baseUrl) : null);
        serviceHearingValuesModel.setCaseRestrictedFlag(getCaseRestrictedFlag());
        serviceHearingValuesModel.setExternalCaseReference(getExternalCaseReference());
        serviceHearingValuesModel.setCaseManagementLocationCode(getCaseManagementLocationCode(caseData));
        serviceHearingValuesModel.setCaseSLAStartDate(getCaseSLAStartDate(caseData));
        serviceHearingValuesModel.setAutoListFlag(getAutoListFlag());
        serviceHearingValuesModel.setHearingType(getHearingType());
        serviceHearingValuesModel.setHearingWindow(getHearingWindow());
        serviceHearingValuesModel.setDuration(getDuration());
        serviceHearingValuesModel.setHearingPriorityType(getHearingPriorityType());
        serviceHearingValuesModel.setNumberOfPhysicalAttendees(getNumberOfPhysicalAttendees());
        serviceHearingValuesModel.setHearingInWelshFlag(getHearingInWelshFlag(caseData));
        serviceHearingValuesModel.setHearingLocations(getHearingLocations(caseData));
        serviceHearingValuesModel.setFacilitiesRequired(getFacilitiesRequired(caseData));
        serviceHearingValuesModel.setListingComments(getListingComments(caseData));
        serviceHearingValuesModel.setHearingRequester(getHearingRequester());
        serviceHearingValuesModel.setPrivateHearingRequiredFlag(getPrivateHearingRequiredFlag());
        serviceHearingValuesModel.setCaseInterpreterRequiredFlag(hasCaseInterpreterRequiredFlag(caseData));
        serviceHearingValuesModel.setPanelRequirements(getPanelRequirements());
        serviceHearingValuesModel.setLeadJudgeContractType(getLeadJudgeContractType());
        serviceHearingValuesModel.setJudiciary(getJudiciary());
        serviceHearingValuesModel.setHearingIsLinkedFlag(getHearingIsLinkedFlag());
        serviceHearingValuesModel.setParties(buildPartyObjectForHearingPayload(caseData, organisationService));
        serviceHearingValuesModel.setScreenFlow(getScreenFlow());
        serviceHearingValuesModel.setVocabulary(getVocabulary());
        serviceHearingValuesModel.setHearingChannels(getHearingChannels(authToken, hmctsServiceID, caseData, categoryService));
        serviceHearingValuesModel.setCaseFlags(getCaseFlags(caseData));
        return serviceHearingValuesModel;
    }
}
