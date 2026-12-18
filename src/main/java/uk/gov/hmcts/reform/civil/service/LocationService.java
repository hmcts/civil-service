package uk.gov.hmcts.reform.civil.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.ccd.client.model.CaseEventDetail;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.genapplication.CaseLocationCivil;
import uk.gov.hmcts.reform.civil.referencedata.model.LocationRefData;
import uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.callback.CaseEvent.JUDGE_TRANSFER_ONLINE_CASE;
import static uk.gov.hmcts.reform.civil.callback.CaseEvent.TRANSFER_ONLINE_CASE;
import static uk.gov.hmcts.reform.civil.enums.CaseState.AWAITING_APPLICANT_INTENTION;
import static uk.gov.hmcts.reform.civil.enums.CaseState.AWAITING_CASE_DETAILS_NOTIFICATION;
import static uk.gov.hmcts.reform.civil.enums.CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_DISCONTINUED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_ISSUED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.CASE_SETTLED;
import static uk.gov.hmcts.reform.civil.enums.CaseState.IN_MEDIATION;
import static uk.gov.hmcts.reform.civil.enums.CaseState.JUDICIAL_REFERRAL;
import static uk.gov.hmcts.reform.civil.enums.CaseState.PENDING_CASE_ISSUED;
import static uk.gov.hmcts.reform.civil.service.referencedata.LocationReferenceDataService.CIVIL_NATIONAL_BUSINESS_CENTRE;
import static uk.gov.hmcts.reform.civil.utils.CaseServiceUtil.getCaseServiceId;

@Service
@RequiredArgsConstructor
@Slf4j
public class LocationService {

    private final LocationReferenceDataService locationRefDataService;
    private final CoreCaseEventDataService coreCaseEventDataService;

    protected static final Set<CaseState> statesBeforeSDO = EnumSet.of(PENDING_CASE_ISSUED, CASE_ISSUED,
                                                                    AWAITING_CASE_DETAILS_NOTIFICATION,
                                                                    AWAITING_RESPONDENT_ACKNOWLEDGEMENT,
                                                                    AWAITING_APPLICANT_INTENTION,
                                                                    IN_MEDIATION, JUDICIAL_REFERRAL);

    protected static final Set<CaseState> settleDiscontinueStates = EnumSet.of(CASE_SETTLED,
                                                                            CASE_DISCONTINUED);

    public Pair<CaseLocationCivil, Boolean> getWorkAllocationLocation(CaseData caseData, String authToken) {
        if (hasSDOBeenMade(caseData)) {
            log.info("WorkAllocation Location If for caseId {}", caseData.getCcdCaseReference());
            CaseLocationCivil caseLocationCivil = assignCaseManagementLocationToMainCaseLocation(caseData, authToken);
            return Pair.of(caseLocationCivil, CIVIL_NATIONAL_BUSINESS_CENTRE.equals(caseLocationCivil.getSiteName()));
        } else {
            log.info("WorkAllocation Location Else for caseId {}", caseData.getCcdCaseReference());
            return getWorkAllocationLocationBeforeSdo(caseData, authToken);
        }
    }

    private Pair<CaseLocationCivil, Boolean> getWorkAllocationLocationBeforeSdo(CaseData caseData, String authToken) {
        List<CaseEventDetail> caseEventDetails = coreCaseEventDataService.getEventsForCase(caseData.getCcdCaseReference().toString());
        List<String> currentEvents = caseEventDetails.stream().map(CaseEventDetail::getId).toList();
        CaseLocationCivil courtLocation;
        if (currentEvents.contains(TRANSFER_ONLINE_CASE.name()) || currentEvents.contains(JUDGE_TRANSFER_ONLINE_CASE.name())) {
            courtLocation = assignCaseManagementLocationToMainCaseLocation(caseData, authToken);
            return Pair.of(courtLocation, CIVIL_NATIONAL_BUSINESS_CENTRE.equals(courtLocation.getSiteName()));
        } else {
            LocationRefData cnbcLocation = locationRefDataService.getCnbcLocation(authToken, getCaseServiceId(caseData.getCaseAccessCategory()));
            courtLocation = new CaseLocationCivil();
            courtLocation.setRegion(cnbcLocation.getRegionId());
            courtLocation.setBaseLocation(cnbcLocation.getEpimmsId());
            courtLocation.setSiteName(cnbcLocation.getSiteName());
            courtLocation.setAddress(cnbcLocation.getCourtAddress());
            courtLocation.setPostcode(cnbcLocation.getPostcode());
        }
        return Pair.of(courtLocation, true);
    }

    private boolean hasSDOBeenMade(CaseData caseData) {
        boolean hasSDOBeenMade =  (!statesBeforeSDO.contains(caseData.getCcdState())
            && !settleDiscontinueStates.contains(caseData.getCcdState()))
            || (!statesBeforeSDO.contains(caseData.getPreviousCCDState())
            && settleDiscontinueStates.contains(caseData.getCcdState()));
        log.info("hasSDOBeenMade If for caseId {} {}", caseData.getCcdCaseReference(), hasSDOBeenMade);
        return hasSDOBeenMade;
    }

    public LocationRefData getWorkAllocationLocationDetails(String baseLocation, String authToken, String serviceId) {
        List<LocationRefData> locationDetails = locationRefDataService.getCourtLocationsByEpimmsId(
            authToken,
            baseLocation,
            serviceId
        );
        if (locationDetails != null && !locationDetails.isEmpty()) {
            return locationDetails.getFirst();
        } else {
            return new LocationRefData();
        }
    }

    private CaseLocationCivil assignCaseManagementLocationToMainCaseLocation(CaseData caseData, String authToken) {
        String epimmsId = Optional.ofNullable(caseData)
            .map(CaseData::getCaseManagementLocation)
            .map(uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil::getBaseLocation)
            .orElse(null);

        String caseRef = (caseData != null) ? String.valueOf(caseData.getCcdCaseReference()) : "unknown";
        if (StringUtils.isEmpty(epimmsId)) {
            throw new IllegalArgumentException(String.format(
                "Base Court Location for main applications not found, in case data for caseId %s", caseRef
            ));
        }

        String region = Optional.of(caseData)
            .map(CaseData::getCaseManagementLocation)
            .map(uk.gov.hmcts.reform.civil.model.defaultjudgment.CaseLocationCivil::getRegion)
            .orElse("unknown");

        log.info("Case managementLocation region {} and base Location {} caseId {}", region, epimmsId, caseRef);

        List<LocationRefData> locationRefDataList =
            locationRefDataService.getCourtLocationsByEpimmsIdWithCML(
                authToken,
                epimmsId,
                getCaseServiceId(caseData.getCaseAccessCategory())
            );

        log.info("CML court locations found : {} for caseId {}",
                 locationRefDataList, caseData.getCcdCaseReference());

        if (CollectionUtils.isEmpty(locationRefDataList)) {
            throw new IllegalArgumentException(String.format(
                "Base Court Location for General applications not found, in location data for caseId %s",
                caseData.getCcdCaseReference()
            ));
        }

        return getCaseLocationCivil(locationRefDataList);
    }

    private static @NonNull CaseLocationCivil getCaseLocationCivil(List<LocationRefData> locationRefDataList) {
        LocationRefData caseManagementLocationDetails = locationRefDataList.getFirst();

        CaseLocationCivil caseLocationCivil = new CaseLocationCivil();
        caseLocationCivil.setRegion(caseManagementLocationDetails.getRegionId());
        caseLocationCivil.setBaseLocation(caseManagementLocationDetails.getEpimmsId());
        caseLocationCivil.setSiteName(caseManagementLocationDetails.getSiteName());
        caseLocationCivil.setAddress(caseManagementLocationDetails.getCourtAddress());
        caseLocationCivil.setPostcode(caseManagementLocationDetails.getPostcode());
        return caseLocationCivil;
    }
}
