package uk.gov.hmcts.reform.civil.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.launchdarkly.FeatureToggleApi;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeatureToggleServiceTest {

    @Mock
    private FeatureToggleApi featureToggleApi;

    private FeatureToggleService featureToggleService;

    @BeforeEach
    void setUp() {
        featureToggleService = new FeatureToggleService(featureToggleApi, List.of("JudgementBuffer", "DefendantResponseDeadline"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenMyFeatureIsEnabledOrDisabled(Boolean toggleState) {
        givenToggle("myFeature", toggleState);

        assertThat(featureToggleService.isFeatureEnabled("myFeature")).isEqualTo(toggleState);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenIsBulkClaimInvoked(Boolean toggleStat) {
        var bulkClaimKey = "bulk_claim_enabled";
        givenToggle(bulkClaimKey, toggleStat);

        assertThat(featureToggleService.isBulkClaimEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenLocationWhiteListed(Boolean toggleStat) {
        final String feature = "case-progression-location-whitelist";
        String location = "000000";
        when(featureToggleApi.isFeatureEnabledForLocation(eq(feature), eq(location), eq(true)))
            .thenReturn(toggleStat);

        assertThat(featureToggleService.isLocationWhiteListedForCaseProgression(location)).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @CsvSource({
        "someLocation, true, true",
        "someLocation, false, false",
        ", true, false",
        ", false, false"
    })
    void shouldReturnCorrectValueBasedOnLocationAndFeatureToggleForGaLips(String location, boolean isFeatureEnabled, boolean expected) {

        if (isFeatureEnabled && location != null) {
            when(featureToggleApi.isFeatureEnabledForLocation(
                "ea-courts-whitelisted-for-ga-lips",
                location,
                false
            )).thenReturn(isFeatureEnabled);
        }

        boolean result = featureToggleService.isLocationWhiteListed(location);

        assertEquals(expected, result);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenisCjesServiceAvailableEnabled(Boolean toggleStat) {
        var key = "isCjesServiceAvailable";
        givenToggle(key, toggleStat);

        assertThat(featureToggleService.isCjesServiceAvailable()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenIsCarmEnabled(Boolean toggleStat) {
        var carmDateKey = "cam-enabled-for-case";

        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
            .setClaimTypeToSpecClaim()
            .build();

        if (toggleStat) {
            when(featureToggleApi.isFeatureEnabledForDate(eq(carmDateKey), anyLong(), eq(false)))
                .thenReturn(true);
        }

        assertThat(featureToggleService.isCarmEnabledForCase(caseData)).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenMultiOrIntermediateTrackEnabled(Boolean toggleStat) {
        var caseFileKey = "multi-or-intermediate-track";

        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
            .build();
        if (toggleStat) {
            when(featureToggleApi.isFeatureEnabledForDate(eq(caseFileKey), anyLong(), eq(false)))
                .thenReturn(true);
        }
        assertThat(featureToggleService.isMultiOrIntermediateTrackEnabled(caseData)).isEqualTo(toggleStat);
    }

    private void givenToggle(String feature, boolean state) {
        when(featureToggleApi.isFeatureEnabled(eq(feature)))
            .thenReturn(state);
    }

    @Test
    void shouldReturnFalse_whenCaseIsNotSpecClaim() {
        CaseData caseData = CaseDataBuilder.builder()
            .atStateClaimIssued()
            .caseAccessCategory(CaseCategory.UNSPEC_CLAIM)
            .build();

        assertThat(featureToggleService.isDashboardEnabledForCase(caseData)).isFalse();

        verifyNoInteractions(featureToggleApi);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenIsDashboardEnabledForCase(Boolean toggleStat) {
        var dashboardKey = "is-dashboard-enabled-for-case";
        when(featureToggleApi.isFeatureEnabledForDate(eq(dashboardKey), anyLong(), eq(false)))
            .thenReturn(toggleStat);

        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
            .setClaimTypeToSpecClaim()
            .build();

        assertThat(featureToggleService.isDashboardEnabledForCase(caseData)).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @CsvSource({
        "someLocation, true, true",
        "someLocation, false, false",
        ", true, false",
        ", false, false"
    })
    void shouldReturnCorrectValueBasedOnLocationAndFeatureToggle(String location, boolean isFeatureEnabled, boolean expected) {

        if (isFeatureEnabled && location != null) {
            when(featureToggleApi.isFeatureEnabledForLocation(
                "case-progression-location-whitelist",
                location,
                true
            )).thenReturn(isFeatureEnabled);
        }

        boolean result = featureToggleService.isCaseProgressionEnabledAndLocationWhiteListed(location);

        assertEquals(expected, result);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenisJOLiveFeedActive(Boolean toggleStat) {
        givenToggle("isJOLiveFeedActive", toggleStat);

        assertThat(featureToggleService.isJOLiveFeedActive()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenIsDefendantNoCOnlineForCase(Boolean toggleStat) {
        var nocOnlineKey = "is-defendant-noc-online-for-case";

        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
            .setClaimTypeToSpecClaim()
            .build();

        when(featureToggleApi.isFeatureEnabledForDate(eq(nocOnlineKey), anyLong(), eq(false)))
            .thenReturn(toggleStat);

        assertThat(featureToggleService.isDefendantNoCOnlineForCase(caseData)).isEqualTo(toggleStat);
    }

    @Test
    void shouldReturnCorrectValue_whenNonLipCase() {
        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued().build();
        assertThat(featureToggleService.isPublicQueryManagementEnabled(caseData)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
        "true,NO,YES",
        "true,YES,NO",
        "true,NO,NO",
        "false,NO,YES",
        "false,YES,NO",
        "false,NO,NO",
    })
    void shouldReturnCorrectValue_whenCuiQueryManagementEnabledLip(boolean toggleStat, YesOrNo applicant1Represented,
                                                                   YesOrNo respondent1Represented) {
        CaseData caseData = CaseDataBuilder.builder().build();
        caseData.setApplicant1Represented(applicant1Represented);
        caseData.setRespondent1Represented(respondent1Represented);
        caseData.setSubmittedDate(LocalDateTime.of(LocalDate.now(), LocalTime.NOON));
        when(featureToggleService.isLipQueryManagementEnabled(caseData)).thenReturn(toggleStat);

        assertThat(featureToggleService.isPublicQueryManagementEnabled(caseData)).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenPublicQueryEnabledLip(Boolean toggleStat) {
        CaseData caseData = CaseDataBuilder.builder().atStateClaimIssued()
            .applicant1Represented(YesOrNo.NO)
            .build();

        when(featureToggleService.isLipQueryManagementEnabled(caseData)).thenReturn(toggleStat);

        assertThat(featureToggleService.isPublicQueryManagementEnabled(caseData)).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldReturnCorrectValue_whenIsOtherRemedyEnabled(Boolean toggleStat) {
        var otherRemedyKey = "other-remedy-enabled";
        givenToggle(otherRemedyKey, toggleStat);

        assertThat(featureToggleService.isOtherRemedyEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenLinkDefendantTestingEnabled(Boolean toggleStat) {
        givenToggle("link-defendant-testing-enabled", toggleStat);
        assertThat(featureToggleService.isLinkDefendantTestingEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenJudgmentBufferEnabled(Boolean toggleStat) {
        givenToggle("judgment-buffer", toggleStat);
        assertThat(featureToggleService.isJudgmentBufferEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenSpringSchedulerEnabled(Boolean toggleStat) {
        givenToggle("spring-scheduler-enabled", toggleStat);
        assertThat(featureToggleService.isSpringSchedulerEnabled("JudgementBuffer")).isEqualTo(toggleStat);
        assertThat(featureToggleService.isSpringSchedulerEnabled("DefendantResponseDeadline")).isEqualTo(toggleStat);
    }

    @Test
    void shouldReturnFalse_whenActiveSchedulersIsEmpty() {
        FeatureToggleService emptyService = new FeatureToggleService(featureToggleApi, List.of());
        givenToggle("spring-scheduler-enabled", true);
        assertThat(emptyService.isSpringSchedulerEnabled("JudgementBufferScheduledTask")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenHmctsAccessMigrationEnabled(Boolean toggleStat) {
        givenToggle("hmcts-access-migration", toggleStat);
        assertThat(featureToggleService.isHmctsAccessMigrationEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenDraftClaimDatabaseEnabled(Boolean toggleStat) {
        givenToggle("cui-draft-claim-database", toggleStat);
        assertThat(featureToggleService.isDraftClaimDatabaseEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenPart36Enabled(Boolean toggleStat) {
        givenToggle("part36-enabled", toggleStat);
        assertThat(featureToggleService.isPart36Enabled()).isEqualTo(toggleStat);
    }
  
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenEarlyClaimTerminationEnabled(Boolean toggleStat) {
        givenToggle("early-claim-termination", toggleStat);
        assertThat(featureToggleService.isEarlyClaimTerminationEnabled()).isEqualTo(toggleStat);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void shouldCallBoolVariation_whenBreathingSpaceEnabled(Boolean toggleStat) {
        givenToggle("cui-breathing-space", toggleStat);
        assertThat(featureToggleService.isBreathingSpaceEnabled()).isEqualTo(toggleStat);
    }
}
