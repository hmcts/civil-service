package uk.gov.hmcts.reform.civil.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import uk.gov.hmcts.reform.civil.ga.model.GeneralApplicationCaseData;
import uk.gov.hmcts.reform.civil.launchdarkly.FeatureToggleApi;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.service.flowstate.predicate.LipPredicate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static uk.gov.hmcts.reform.civil.enums.CaseCategory.SPEC_CLAIM;
import static uk.gov.hmcts.reform.civil.ga.service.flowstate.GaFlowPredicate.caseContainsLiPGa;
import static uk.gov.hmcts.reform.civil.utils.JudgeReallocatedClaimTrack.judgeReallocatedTrackOrAlreadyMinti;

@Slf4j
@Service
public class FeatureToggleService {

    private final List<String> activeSchedulers;
    private final FeatureToggleApi featureToggleApi;

    public FeatureToggleService(FeatureToggleApi featureToggleApi,
                                @Value("${scheduler.active-schedulers}") List<String> activeSchedulers) {
        this.featureToggleApi = featureToggleApi;
        this.activeSchedulers = activeSchedulers;
    }

    public boolean isFeatureEnabled(String feature) {
        return this.featureToggleApi.isFeatureEnabled(feature);
    }

    public boolean isBulkClaimEnabled() {
        return this.featureToggleApi.isFeatureEnabled("bulk_claim_enabled");
    }

    public boolean isLocationWhiteListedForCaseProgression(String locationEpimms) {
        return
            // because default value is true
            locationEpimms != null
                && featureToggleApi
                .isFeatureEnabledForLocation(
                    "case-progression-location-whitelist",
                    locationEpimms,
                    true
                );
    }

    public boolean isCjesServiceAvailable() {
        return featureToggleApi.isFeatureEnabled("isCjesServiceAvailable");
    }

    public boolean isCarmEnabledForCase(CaseData caseData) {
        ZoneId zoneId = ZoneId.systemDefault();
        long epoch = caseData.getSubmittedDate().atZone(zoneId).toEpochSecond();
        boolean isSpecClaim = SPEC_CLAIM.equals(caseData.getCaseAccessCategory());
        return isSpecClaim
            && featureToggleApi.isFeatureEnabledForDate("cam-enabled-for-case",
                                                        epoch, false);
    }

    public boolean isMultiOrIntermediateTrackEnabled(CaseData caseData) {
        ZoneId zoneId = ZoneId.systemDefault();
        long epoch;
        if (caseData.getSubmittedDate() == null) {
            epoch = LocalDateTime.now().atZone(zoneId).toEpochSecond();
        } else {
            epoch = caseData.getSubmittedDate().atZone(zoneId).toEpochSecond();
        }
        boolean multiOrIntermediateTrackEnabled = featureToggleApi.isFeatureEnabledForDate("multi-or-intermediate-track", epoch, false);
        boolean judgeReallocatedTrackOrAlreadyMinti = judgeReallocatedTrackOrAlreadyMinti(caseData, multiOrIntermediateTrackEnabled);
        return multiOrIntermediateTrackEnabled || judgeReallocatedTrackOrAlreadyMinti;
    }

    public boolean isDashboardEnabledForCase(CaseData caseData) {
        if (!SPEC_CLAIM.equals(caseData.getCaseAccessCategory())) {
            return false;
        }

        ZoneId zoneId = ZoneId.systemDefault();
        long epoch;
        if (caseData.getSubmittedDate() == null) {
            epoch = LocalDateTime.now().atZone(zoneId).toEpochSecond();
        } else {
            epoch = caseData.getSubmittedDate().atZone(zoneId).toEpochSecond();
        }
        return featureToggleApi.isFeatureEnabledForDate("is-dashboard-enabled-for-case", epoch, false);
    }

    public boolean isCaseProgressionEnabledAndLocationWhiteListed(String location) {
        return location != null
            && featureToggleApi.isFeatureEnabledForLocation("case-progression-location-whitelist", location, true);
    }

    public boolean isLocationWhiteListed(String location) {
        return location != null
            && featureToggleApi.isFeatureEnabledForLocation("ea-courts-whitelisted-for-ga-lips", location, false);
    }

    public boolean isJOLiveFeedActive() {
        return featureToggleApi.isFeatureEnabled("isJOLiveFeedActive");
    }

    public boolean isDefendantNoCOnlineForCase(CaseData caseData)  {
        ZoneId zoneId = ZoneId.systemDefault();
        long epoch;
        if (caseData.getSubmittedDate() == null) {
            epoch = LocalDateTime.now().atZone(zoneId).toEpochSecond();
        } else {
            epoch = caseData.getSubmittedDate().atZone(zoneId).toEpochSecond();
        }
        return featureToggleApi.isFeatureEnabledForDate("is-defendant-noc-online-for-case", epoch, false);
    }

    // if deleting this, also handle isQMPdfGeneratorEnabled() below
    public boolean isPublicQueryManagementEnabled(CaseData caseData) {
        if (LipPredicate.caseContainsLiP.test(caseData)) {
            return isLipQueryManagementEnabled(caseData);
        }
        return true;
    }

    public boolean isPublicQueryManagementEnabledGa(GeneralApplicationCaseData caseData) {
        if (caseContainsLiPGa.test(caseData)) {
            return isLipQueryManagementEnabledGa(caseData);
        }
        return true;
    }

    public boolean isWelshEnabledForMainCase() {
        return featureToggleApi.isFeatureEnabled("enableWelshForMainCase");
    }

    public boolean isLipQueryManagementEnabled(CaseData caseData) {
        ZoneId zoneId = ZoneId.systemDefault();
        long epoch = caseData.getSubmittedDate().atZone(zoneId).toEpochSecond();
        return featureToggleApi.isFeatureEnabledForDate("cui-query-management", epoch, false);
    }

    public boolean isLipQueryManagementEnabledGa(GeneralApplicationCaseData caseData) {
        ZoneId zoneId = ZoneId.systemDefault();
        LocalDateTime mainCaseSubmittedDate = caseData.getMainCaseSubmittedDate();
        if (mainCaseSubmittedDate == null) {
            return false;
        }
        long epoch = mainCaseSubmittedDate.atZone(zoneId).toEpochSecond();
        return featureToggleApi.isFeatureEnabledForDate("cui-query-management", epoch, false);
    }

    public boolean isOtherRemedyEnabled() {
        return featureToggleApi.isFeatureEnabled("other-remedy-enabled");
    }

    public boolean isLinkDefendantTestingEnabled() {
        return featureToggleApi.isFeatureEnabled("link-defendant-testing-enabled");
    }

    public boolean isJudgmentBufferEnabled() {
        return featureToggleApi.isFeatureEnabled("judgment-buffer");
    }

    public boolean isSpringSchedulerEnabled(String schedulerName) {
        return featureToggleApi.isFeatureEnabled("spring-scheduler-enabled")
            && activeSchedulers.contains(schedulerName);
    }

    public boolean isHmctsAccessMigrationEnabled() {
        return featureToggleApi.isFeatureEnabled("hmcts-access-migration");
    }

    public boolean isDraftClaimDatabaseEnabled() {
        return featureToggleApi.isFeatureEnabled("cui-draft-claim-database");
    }

    public boolean isPart36Enabled() {
        return featureToggleApi.isFeatureEnabled("part36-enabled");
    }
  
    public boolean isEarlyClaimTerminationEnabled() {
        return featureToggleApi.isFeatureEnabled("early-claim-termination");
    }

    public boolean isBreathingSpaceEnabled() {
        return featureToggleApi.isFeatureEnabled("cui-breathing-space");
    }
}
