package uk.gov.hmcts.reform.civil.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.hmcts.reform.ccd.model.Organisation;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.documentmanagement.model.CaseDocument;
import uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType;
import uk.gov.hmcts.reform.civil.enums.AllocatedTrack;
import uk.gov.hmcts.reform.civil.enums.FeeType;
import uk.gov.hmcts.reform.civil.enums.MediationDecision;
import uk.gov.hmcts.reform.civil.enums.PaymentType;
import uk.gov.hmcts.reform.civil.enums.RespondentResponsePartAdmissionPaymentTimeLRspec;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.handler.callback.user.spec.show.ResponseOneVOneShowTag;
import uk.gov.hmcts.reform.civil.model.citizenui.CaseDataLiP;
import uk.gov.hmcts.reform.civil.model.citizenui.ClaimantLiPResponse;
import uk.gov.hmcts.reform.civil.model.citizenui.ClaimantMediationLip;
import uk.gov.hmcts.reform.civil.model.citizenui.FeePaymentOutcomeDetails;
import uk.gov.hmcts.reform.civil.model.citizenui.RespondentLiPResponse;
import uk.gov.hmcts.reform.civil.model.citizenui.dto.RepaymentDecisionType;
import uk.gov.hmcts.reform.civil.model.common.DynamicList;
import uk.gov.hmcts.reform.civil.model.common.DynamicListElement;
import uk.gov.hmcts.reform.civil.model.common.Element;
import uk.gov.hmcts.reform.civil.model.dq.RecurringExpenseLRspec;
import uk.gov.hmcts.reform.civil.model.dq.RecurringIncomeLRspec;
import uk.gov.hmcts.reform.civil.model.dq.Respondent1DQ;
import uk.gov.hmcts.reform.civil.sampledata.CaseDataBuilder;
import uk.gov.hmcts.reform.civil.sampledata.PartyBuilder;
import uk.gov.hmcts.reform.civil.utils.ElementUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static java.math.BigDecimal.ZERO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.DEFENCE_TRANSLATED_DOCUMENT;
import static uk.gov.hmcts.reform.civil.documentmanagement.model.DocumentType.SDO_ORDER;
import static uk.gov.hmcts.reform.civil.enums.AllocatedTrack.FAST_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.AllocatedTrack.MULTI_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.CaseCategory.SPEC_CLAIM;
import static uk.gov.hmcts.reform.civil.enums.PaymentStatus.FAILED;
import static uk.gov.hmcts.reform.civil.enums.PaymentStatus.SUCCESS;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec.FULL_ADMISSION;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec.FULL_DEFENCE;
import static uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec.PART_ADMISSION;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.element;
import static uk.gov.hmcts.reform.civil.utils.ElementUtils.wrapElements;

@ExtendWith(MockitoExtension.class)
class CaseDataTest {

    private static final BigDecimal CLAIM_FEE = new BigDecimal(2000);

    @Mock
    private Party mockApplicant1;

    @Mock
    private IdamUserDetails mockClaimantUserDetails;

    @Mock
    private IdamUserDetails mockApplicantSolicitor1UserDetails;

    @Spy // Using @Spy to test a real method of CaseData while mocking its dependencies
    private CaseData caseDataSpy = CaseDataBuilder.builder().build();

    @ParameterizedTest
    @CsvSource({
        "true, -1, false, false, true",
        "false,-1, false, false, false",
        "true,   , false, false, false",
        "true,  0, false, false, false",
        "true,  1, false, false, false",
        "true, -1, true,  false, false",
        "true, -1, false, true,  false"
    })
    void evaluatesUnansweredExtensionAtSuppliedTime(boolean extended, Integer deadlineOffset, boolean responseDated,
                                                     boolean responseTyped, boolean expected) {
        LocalDateTime now = LocalDateTime.of(2025, 2, 7, 16, 0);
        CaseData claim = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        claim.setRespondent1TimeExtensionDate(extended ? now.minusWeeks(2) : null);
        claim.setRespondent1ResponseDeadline(deadlineOffset == null ? null : now.plusDays(deadlineOffset));
        claim.setRespondent1ResponseDate(responseDated ? now : null);
        claim.setRespondent1ClaimResponseTypeForSpec(responseTyped ? FULL_DEFENCE : null);

        assertThat(claim.hasExpiredUnansweredResponseExtension(now)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"WELSH,1,true", "BOTH,1,true", "ENGLISH,1,false", "WELSH,,false", "WELSH,-1,false"})
    void checksWelshExtensionAtJudgmentRequestTime(String language, Integer daysAfterDeadline, boolean expected) {
        LocalDateTime deadline = LocalDateTime.of(2025, 2, 7, 16, 0);
        CaseData claim = CaseDataBuilder.builder().atStateClaimDetailsNotified().build();
        claim.setRespondent1TimeExtensionDate(deadline.minusWeeks(2));
        claim.setRespondent1ResponseDeadline(deadline);
        claim.setCaseDataLiP(new CaseDataLiP().setRespondent1LiPResponse(
            new RespondentLiPResponse().setRespondent1ResponseLanguage(language)));
        claim.setJoDJCreatedDate(daysAfterDeadline == null ? null : deadline.plusDays(daysAfterDeadline));

        assertThat(claim.hasWelshDefaultJudgmentRequestAfterExtension()).isEqualTo(expected);
    }

    @Test
    @DisplayName("Should return Applicant1's party email when available")
    void shouldReturnApplicant1PartyEmail_whenPresent() {
        String expectedEmail = "applicant1@example.com";
        when(mockApplicant1.getPartyEmail()).thenReturn(expectedEmail);
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertEquals(expectedEmail, actualEmail);
    }

    @Test
    @DisplayName("Should return ClaimantUserDetails email if Applicant1's party email is null")
    void shouldReturnClaimantUserDetailsEmail_whenApplicant1EmailIsNull() {
        String expectedEmail = "claimant@example.com";
        when(mockApplicant1.getPartyEmail()).thenReturn(null);
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        when(mockClaimantUserDetails.getEmail()).thenReturn(expectedEmail);
        doReturn(mockClaimantUserDetails).when(caseDataSpy).getClaimantUserDetails();

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertEquals(expectedEmail, actualEmail);
    }

    @Test
    @DisplayName("Should return SolicitorUserDetails email if Applicant1 and Claimant emails are null")
    void shouldReturnSolicitorEmail_whenApplicantAndClaimantEmailsAreNull() {
        String expectedEmail = "solicitor@example.com";
        when(mockApplicant1.getPartyEmail()).thenReturn(null);
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        // Scenario 1: ClaimantUserDetails object is null
        doReturn(null).when(caseDataSpy).getClaimantUserDetails();

        when(mockApplicantSolicitor1UserDetails.getEmail()).thenReturn(expectedEmail);
        doReturn(mockApplicantSolicitor1UserDetails).when(caseDataSpy).getApplicantSolicitor1UserDetails();

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertEquals(expectedEmail, actualEmail);
    }

    @Test
    @DisplayName("Should return SolicitorUserDetails email if Applicant1 email is null and ClaimantUserDetails has null email")
    void shouldReturnSolicitorEmail_whenApplicantEmailIsNullAndClaimantUserDetailsHasNullEmail() {
        String expectedEmail = "solicitor@example.com";
        when(mockApplicant1.getPartyEmail()).thenReturn(null);
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        // Scenario 2: ClaimantUserDetails object exists but its email is null
        when(mockClaimantUserDetails.getEmail()).thenReturn(null);
        doReturn(mockClaimantUserDetails).when(caseDataSpy).getClaimantUserDetails();

        when(mockApplicantSolicitor1UserDetails.getEmail()).thenReturn(expectedEmail);
        doReturn(mockApplicantSolicitor1UserDetails).when(caseDataSpy).getApplicantSolicitor1UserDetails();

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertEquals(expectedEmail, actualEmail);
    }

    @Test
    @DisplayName("Should return null if all email sources are null or empty")
    void shouldReturnNull_whenAllEmailSourcesAreNullOrEmpty() {
        when(mockApplicant1.getPartyEmail()).thenReturn(null);
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        // ClaimantUserDetails object exists but its email is null
        when(mockClaimantUserDetails.getEmail()).thenReturn(null);
        doReturn(mockClaimantUserDetails).when(caseDataSpy).getClaimantUserDetails();

        // ApplicantSolicitor1UserDetails object exists but its email is null
        when(mockApplicantSolicitor1UserDetails.getEmail()).thenReturn(null);
        doReturn(mockApplicantSolicitor1UserDetails).when(caseDataSpy).getApplicantSolicitor1UserDetails();

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertNull(actualEmail);
    }

    @Test
    @DisplayName("Should return null if all user detail objects themselves are null")
    void shouldReturnNull_whenAllUserDetailsObjectsAreNull() {
        when(mockApplicant1.getPartyEmail()).thenReturn(null); // Applicant1 exists, but email is null
        doReturn(mockApplicant1).when(caseDataSpy).getApplicant1();

        doReturn(null).when(caseDataSpy).getClaimantUserDetails(); // ClaimantUserDetails object is null
        doReturn(null).when(caseDataSpy).getApplicantSolicitor1UserDetails(); // ApplicantSolicitor1UserDetails object is null

        String actualEmail = caseDataSpy.getApplicant1Email();

        assertNull(actualEmail);
    }

    @Test
    @DisplayName("Should throw NullPointerException if getApplicant1() returns null (due to .getPartyEmail() call)")
    void shouldThrowNPE_whenGetApplicant1ReturnsNull() {
        doReturn(null).when(caseDataSpy).getApplicant1();

        assertThrows(NullPointerException.class, () -> {
            caseDataSpy.getApplicant1Email();
        }, "Expected NullPointerException because getApplicant1().getPartyEmail() will be invoked on a null Applicant object");
    }

    @Test
    void applicant1Proceed_when1v1() {
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1ProceedWithClaim(YesOrNo.YES)
            .build();
        assertEquals(YesOrNo.YES, caseData.getApplicant1ProceedsWithClaimSpec());
    }

    @Test
    void applicant1Proceed_when2v1() {
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1ProceedWithClaimSpec2v1(YesOrNo.YES)
            .build();
        assertEquals(YesOrNo.YES, caseData.getApplicant1ProceedsWithClaimSpec());
    }

    @Test
    void givenApplicantAgreedToMediation_whenHasClaimantAgreedToFreeMediation_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .caseDataLiP(new CaseDataLiP()
                             .setApplicant1ClaimMediationSpecRequiredLip(new ClaimantMediationLip()
                                                                          .setHasAgreedFreeMediation(MediationDecision.Yes)))
            .build();
        //When
        boolean result = caseData.hasClaimantAgreedToFreeMediation();
        //Then
        assertThat(result).isTrue();
    }

    @Test
    void givenNoDataForAgreedToMediation_whenHasClaimantAgreedToFeeMediation_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        boolean result = caseData.hasClaimantAgreedToFreeMediation();
        //Then
        assertThat(result).isFalse();
    }

    @Test
    void givenApplicantDidNotAgreeToFreeMediation_whenHasClaimantAgreedToFeeMediation_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .caseDataLiP(new CaseDataLiP()
                             .setApplicant1ClaimMediationSpecRequiredLip(new ClaimantMediationLip()
                                                                          .setHasAgreedFreeMediation(MediationDecision.No)))
            .build();
        //When
        boolean result = caseData.hasClaimantAgreedToFreeMediation();
        //Then
        assertThat(result).isFalse();
    }

    @Test
    void givenNotOneVTwoTwoLegalRepCaseResponseFullDefence_whenIsRespondentResponseFullDefence_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().respondent1ClaimResponseTypeForSpec(FULL_DEFENCE).build();
        //When
        boolean result = caseData.isRespondentResponseFullDefence();
        //Then
        assertThat(result).isTrue();
    }

    @Test
    void givenNotOneVTwoTwoLegalRepCaseResponsePartAdmit_whenIsRespondentResponseFullDefence_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().respondent1ClaimResponseTypeForSpec(PART_ADMISSION).build();
        //When
        boolean result = caseData.isRespondentResponseFullDefence();
        //Then
        assertThat(result).isFalse();
    }

    @Test
    void givenOneVTwoTwoLegalRepCaseRespondent1FullDefence_whenIsRespondentResponseFullDefence_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1(new PartyBuilder().build())
            .respondent2(new PartyBuilder().build())
            .applicant1(new PartyBuilder().build())
            .respondent1ClaimResponseTypeForSpec(FULL_DEFENCE)
            .build();
        //When
        boolean result = caseData.isRespondentResponseFullDefence();
        //Then
        assertThat(result).isFalse();
    }

    @Test
    void givenOneVTwoTwoLegalRepCaseRespondent1And2FullDefence_whenIsRespondentResponseFullDefence_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1(new PartyBuilder().build())
            .respondent2(new PartyBuilder().build())
            .applicant1(new PartyBuilder().build())
            .respondent1ClaimResponseTypeForSpec(FULL_DEFENCE)
            .respondent2ClaimResponseTypeForSpec(FULL_DEFENCE)
            .build();
        //When
        boolean result = caseData.isRespondentResponseFullDefence();
        //Then
        assertThat(result).isTrue();
    }

    @Test
    void applicant_partAdmitClaimSettled() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertTrue(caseData.isPartAdmitClaimSettled());
    }

    @Test
    void applicant_partAdmitClaimNotSettled() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.NO)
            .build();
        //When
        //Then
        assertTrue(caseData.isPartAdmitClaimNotSettled());
    }

    @Test
    void applicant_isClaimPartAdmitSpec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .build();
        //When
        //Then
        assertTrue(caseData.isPartAdmitClaimSpec());
    }

    @Test
    void applicant_isPartAdmitIntentionToSettleClaim() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertTrue(caseData.isClaimantIntentionSettlePartAdmit());
    }

    @Test
    void applicant_isPartAdmitIntentionNotToSettleClaim() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.NO)
            .build();
        //When
        //Then
        assertTrue(caseData.isClaimantIntentionNotSettlePartAdmit());
    }

    @Test
    void applicant_isPartAdmitConfirmAmountPaid() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertTrue(caseData.isClaimantConfirmAmountPaidPartAdmit());
    }

    @Test
    void applicant_isPartAdmitConfirmAmountNotPaid() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.NO)
            .build();
        assertTrue(caseData.isClaimantConfirmAmountNotPaidPartAdmit());
    }

    @Test
    void givenRespondentUnrepresentedAndOnevOne_whenIsLRvLipOneVOne_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1Represented(YesOrNo.NO)
            .applicant1Represented(YesOrNo.YES)
            .respondent1(new Party())
            .applicant1(new Party())
            .build();
        //Then
        assertTrue(caseData.isLRvLipOneVOne());
    }

    @Test
    void givenRespondentRepresentedAndOnevOne_whenIsLRvLipOneVOne_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1Represented(YesOrNo.YES)
            .applicant1Represented(YesOrNo.YES)
            .respondent1(new Party())
            .applicant1(new Party())
            .build();
        //Then
        assertFalse(caseData.isLRvLipOneVOne());
    }

    @Test
    void givenApplicantUnrepresentedAndOnevOne_whenIsLRvLipOneVOne_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1Represented(YesOrNo.NO)
            .applicant1Represented(YesOrNo.NO)
            .respondent1(new Party())
            .applicant1(new Party())
            .build();
        //Then
        assertFalse(caseData.isLRvLipOneVOne());
    }

    @Test
    void givenRespondentUnrepresentedAndApplicantUnrepresentedAndOnevOne_whenIsLipvLipOneVOne_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1Represented(YesOrNo.NO)
            .applicant1Represented(YesOrNo.NO)
            .respondent1(new Party())
            .applicant1(new Party())
            .build();
        //Then
        assertTrue(caseData.isLipvLipOneVOne());
    }

    @Test
    void givenApplicantUnrepresented_whenIsApplicant1NotRepresented_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1Represented(YesOrNo.NO)
            .applicant1(new Party())
            .build();
        //Then
        assertTrue(caseData.isApplicant1NotRepresented());
    }

    @Test
    void givenApplicantRepresented_whenIsApplicant1NotRepresented_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1Represented(YesOrNo.YES)
            .applicant1(new Party())
            .build();
        //Then
        assertFalse(caseData.isApplicant1NotRepresented());
    }

    @Test
    void isClaimantNotSettlePartAdmitClaim_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.NO)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.NO)
            .applicant1AcceptAdmitAmountPaidSpec(YesOrNo.NO)
            .build();
        //When
        //Then
        assertTrue(caseData.isClaimantNotSettlePartAdmitClaim());
    }

    @Test
    void isClaimantNotSettlePartAdmitClaim_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.YES)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .applicant1AcceptAdmitAmountPaidSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertFalse(caseData.isClaimantNotSettlePartAdmitClaim());
    }

    @Test
    void doesPartPaymentRejectedOrItsFullDefenceResponse_fullDefence() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_DEFENCE)
            .applicant1ProceedWithClaim(YesOrNo.YES)
            .applicant1ProceedWithClaimSpec2v1(YesOrNo.YES)
            .build();
        //When
        //Then
        assertEquals(YesOrNo.YES, caseData.doesPartPaymentRejectedOrItsFullDefenceResponse());
    }

    @Test
    void doesPartPaymentRejectedOrItsFullDefenceResponse_partAdmitRejectYes() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.NO)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.NO)
            .applicant1AcceptAdmitAmountPaidSpec(YesOrNo.NO)
            .build();
        //When
        //Then
        assertEquals(YesOrNo.YES, caseData.doesPartPaymentRejectedOrItsFullDefenceResponse());
    }

    @Test
    void doesPartPaymentRejectedOrItsFullDefenceResponse_partAdmitRejectNo() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.YES)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .applicant1AcceptAdmitAmountPaidSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertEquals(YesOrNo.NO, caseData.doesPartPaymentRejectedOrItsFullDefenceResponse());
    }

    @Test
    void hasDefendantNotAgreedToFreeMediation_Yes() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimMediationSpecRequired(YesOrNo.YES)
            .build();
        //When
        //Then
        assertFalse(caseData.hasDefendantNotAgreedToFreeMediation());
    }

    @Test
    void hasDefendantNotAgreedToFreeMediation_No() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimMediationSpecRequired(YesOrNo.NO)
            .build();
        //When
        //Then
        assertTrue(caseData.hasDefendantNotAgreedToFreeMediation());
    }

    @Test
    void isFastTrackClaim_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimTrack(AllocatedTrack.FAST_CLAIM.name())
            .build();
        //When
        //Then
        assertTrue(caseData.isFastTrackClaim());
    }

    @Test
    void isFastTrackClaim_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimTrack(AllocatedTrack.SMALL_CLAIM.name())
            .build();
        //When
        //Then
        assertFalse(caseData.isFastTrackClaim());
    }

    @Test
    void isSmallClaim_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimTrack(AllocatedTrack.SMALL_CLAIM.name())
            .build();
        //When
        //Then
        assertTrue(caseData.isSmallClaim());
    }

    @Test
    void isSmallClaim_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .responseClaimTrack(FAST_CLAIM.name())
            .build();
        //When
        //Then
        assertFalse(caseData.isSmallClaim());
    }

    @Test
    void isRejectWithMediation_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.YES)
            .applicant1PartAdmitIntentionToSettleClaimSpec(YesOrNo.YES)
            .build();
        //When
        //Then
        assertFalse(caseData.isRejectWithNoMediation());
    }

    @Test
    void isRejectWithMediation_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1PartAdmitConfirmAmountPaidSpec(YesOrNo.NO)
            .responseClaimMediationSpecRequired(YesOrNo.NO)
            .build();
        //When
        //Then
        assertTrue(caseData.isRejectWithNoMediation());
    }

    @Test
    void shouldGetApplicantOrganisationId_whenOrganisationDetailsArePresent() {
        //Given
        String organisationId = "1245";
        CaseData caseData = CaseDataBuilder.builder()
            .applicant1OrganisationPolicy(new OrganisationPolicy().setOrganisation(new Organisation().setOrganisationID(organisationId)))
            .build();
        //When
        String result = caseData.getApplicantOrganisationId();
        //Then
        assertThat(result).isEqualTo(organisationId);
    }

    @Test
    void shouldReturnEmptyString_whenNoOrganisationDetailsArePresent() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        String result = caseData.getApplicantOrganisationId();
        //Then
        assertThat(result).isEmpty();
    }

    @Test
    void isTranslatedDocumentUploaded_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(null).build();
        //When
        //Then
        assertFalse(caseData.isTranslatedDocumentUploaded());
    }

    @Test
    void isTranslatedDocumentUploaded_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(wrapElements(new CaseDocument().setDocumentType(DEFENCE_TRANSLATED_DOCUMENT))).build();
        //When
        //Then
        assertTrue(caseData.isTranslatedDocumentUploaded());
    }

    @Test
    void getSDOOrderDocument_WhenItPresent() {
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(wrapElements(new CaseDocument().setDocumentType(SDO_ORDER))).build();
        //When
        Optional<Element<CaseDocument>> caseDocument = caseData.getSDODocument();
        //Then
        assertEquals(SDO_ORDER, caseDocument.get().getValue().getDocumentType());
    }

    @Test
    void getSDOOrderDocument_shouldReturnLatest_WhenItPresent() {
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(wrapElements(
                new CaseDocument().setDocumentType(SDO_ORDER)
                    .setCreatedDatetime(LocalDateTime.now().minusDays(2)).setDocumentName("Doc1"),
                new CaseDocument().setDocumentType(SDO_ORDER)
                    .setCreatedDatetime(LocalDateTime.now().minusDays(1)).setDocumentName("Doc2")
            )).build();
        //When
        Optional<Element<CaseDocument>> caseDocument = caseData.getSDODocument();
        //Then
        assertEquals(SDO_ORDER, caseDocument.get().getValue().getDocumentType());
        assertEquals("Doc2", caseDocument.get().getValue().getDocumentName());
    }

    @Test
    void getSDOOrderDocument_WhenItsNull() {
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(null).build();
        //When
        Optional<Element<CaseDocument>> caseDocument = caseData.getSDODocument();
        //Then
        assertTrue(caseDocument.isEmpty());
    }

    void isPartAdmitPayImmediatelyAccepted_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.PART_ADMISSION)
            .applicant1AcceptAdmitAmountPaidSpec(YES)
            .showResponseOneVOneFlag(ResponseOneVOneShowTag.ONE_V_ONE_PART_ADMIT_PAY_IMMEDIATELY)
            .caseAccessCategory(SPEC_CLAIM)
            .build();
        //When
        //Then
        assertTrue(caseData.isPartAdmitPayImmediatelyAccepted());
    }

    @Test
    void isPartAdmitPayImmediatelyAccepted_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        //Then
        assertFalse(caseData.isPartAdmitPayImmediatelyAccepted());
    }

    @Test
    void shouldReturnTrueWhenResponseIsFullAdmit() {
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(FULL_ADMISSION)
            .build();
        assertTrue(caseData.isFullAdmitClaimSpec());
    }

    @Test
    void shouldReturnFalseWhenResponseIsNotFullAdmit() {
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .build();
        assertFalse(caseData.isFullAdmitClaimSpec());
    }

    @Test
    void shouldReturnRecurringIncomeForFullAdmitWhenTheyExist() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(FULL_ADMISSION)
            .respondent1DQ(new Respondent1DQ().setRespondent1DQRecurringIncomeFA(List.of(element(
                new RecurringIncomeLRspec()))))
            .build();
        //When
        List<Element<RecurringIncomeLRspec>> results = caseData.getRecurringIncomeForRespondent1();
        //Then
        assertThat(results).isNotNull();
    }

    @Test
    void shouldReturnRecurringIncomeForNonFullAdmitCaseWhenTheyExist() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .respondent1DQ(new Respondent1DQ().setRespondent1DQRecurringIncome(List.of(element(
                new RecurringIncomeLRspec()))))
            .build();
        //When
        List<Element<RecurringIncomeLRspec>> results = caseData.getRecurringIncomeForRespondent1();
        //Then
        assertThat(results).isNotNull();
    }

    @Test
    void shouldReturnNullForRecurringIncomeWhenRespondentDqIsNull() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        List<Element<RecurringIncomeLRspec>> results = caseData.getRecurringIncomeForRespondent1();
        //Then
        assertThat(results).isNull();
    }

    @Test
    void shouldReturnRecurringExpensesForFullAdmitWhenTheyExist() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(FULL_ADMISSION)
            .respondent1DQ(new Respondent1DQ().setRespondent1DQRecurringExpensesFA(List.of(element(
                new RecurringExpenseLRspec()))))
            .build();

        //When
        List<Element<RecurringExpenseLRspec>> results = caseData.getRecurringExpensesForRespondent1();
        //Then
        assertThat(results).isNotNull();
    }

    @Test
    void shouldReturnRecurringExpensesForNonFullAdmitWhenTheyExist() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
            .respondent1DQ(new Respondent1DQ().setRespondent1DQRecurringExpenses(List.of(element(
                new RecurringExpenseLRspec()))))
            .build();

        //When
        List<Element<RecurringExpenseLRspec>> results = caseData.getRecurringExpensesForRespondent1();
        //Then
        assertThat(results).isNotNull();
    }

    @Test
    void shouldReturnNullForRecurringExpensesWhenRespondent1DQIsNull() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        List<Element<RecurringExpenseLRspec>> results = caseData.getRecurringExpensesForRespondent1();
        //Then
        assertThat(results).isNull();
    }

    @Test
    void isApplicationDeadlineNotPassed_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        //Then
        assertFalse(caseData.getApplicant1ResponseDeadlinePassed());
    }

    @Test
    void isApplicationDeadlinePassed_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStatePastApplicantResponseDeadline().build();
        //When
        //Then
        assertTrue(caseData.getApplicant1ResponseDeadlinePassed());
    }

    @Test
    void shouldReturnEmptyArrayListOfManageDocumentsIfNull() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        //Then
        assertThat(caseData.getManageDocumentsList()).isNotNull();
        assertThat(caseData.getManageDocumentsList()).isEmpty();

    }

    @Test
    void shouldReturnTrueWhenBilingual() {

        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .build();
        caseData.setClaimantBilingualLanguagePreference("BOTH");

        //When
        boolean result = caseData.isClaimantBilingual();

        //Then
        assertTrue(result);
    }

    @Test
    void shouldReturnTrueWhenRespondentSignSettlementAgreementIsNotNull() {

        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .caseDataLip(new CaseDataLiP().setRespondentSignSettlementAgreement(YesOrNo.NO))
            .build();

        //When
        boolean isRespondentSignSettlementAgreement = caseData.isRespondentRespondedToSettlementAgreement();

        //Then
        assertTrue(isRespondentSignSettlementAgreement);
    }

    @Test
    void shouldReturnFalseWhenRespondentSignSettlementAgreementIsNull() {

        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .caseDataLip(new CaseDataLiP())
            .build();

        //When
        boolean isRespondentSignSettlementAgreement = caseData.isRespondentRespondedToSettlementAgreement();

        //Then
        assertFalse(isRespondentSignSettlementAgreement);
    }

    @Test
    void isSignSettlementAgreementDeadlineNotExpired_thenFalse() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStatePriorToRespondToSettlementAgreementDeadline().build();
        //When
        //Then
        assertThat(caseData.isSettlementAgreementDeadlineExpired()).isFalse();
    }

    @Test
    void isSignSettlementAgreementDeadlineExpired_thenTrue() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().atStatePastRespondToSettlementAgreementDeadline().build();
        //When
        //Then
        assertThat(caseData.isSettlementAgreementDeadlineExpired()).isTrue();
    }

    @Test
    void shouldReturnClaimFeeInPence_whenClaimFeeExists() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .claimFee(new Fee().setCalculatedAmountInPence(CLAIM_FEE))
            .build();
        //When
        BigDecimal fee = caseData.getCalculatedClaimFeeInPence();
        //Then
        assertThat(fee).isEqualTo(CLAIM_FEE);
    }

    @Test
    void shouldReturnClaimAmountBreakupDetails_whenExists() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .claimAmountBreakup(List.of(new ClaimAmountBreakup()
                                            .setId("1").setValue(new ClaimAmountBreakupDetails()
                                                               .setClaimAmount(new BigDecimal("122"))
                                                               .setClaimReason("Reason"))))
            .build();
        //When
        List<ClaimAmountBreakupDetails> result = caseData.getClaimAmountBreakupDetails();
        //Then
        assertThat(result).isNotEmpty();
    }

    @Test
    void shouldReturnZero_whenClaimFeeIsNull() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        BigDecimal fee = caseData.getCalculatedClaimFeeInPence();
        //Then
        assertThat(fee).isEqualTo(ZERO);
    }

    @Test
    void shouldReturnNull_whenNoClaimFeePresent() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        BigDecimal claimAmount = caseData.getClaimAmountInPounds();
        //Then
        assertThat(claimAmount).isNull();
    }

    @Test
    void shouldReturnClaimValueInPounds_whenClaimValuePresent() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .claimValue(new ClaimValue()
                            .setStatementOfValueInPennies(new BigDecimal(1000)))
            .build();
        //When
        BigDecimal claimAmount = caseData.getClaimAmountInPounds();
        //Then
        assertThat(claimAmount).isEqualTo(new BigDecimal(10).setScale(2));
    }

    @Test
    void shouldReturnClaimValueInPounds_whenTotalClaimAmountPresent() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .totalClaimAmount(new BigDecimal(1000))
            .build();
        //When
        BigDecimal claimAmount = caseData.getClaimAmountInPounds();
        //Then
        assertThat(claimAmount).isEqualTo(new BigDecimal(1000).setScale(2));
    }

    @Test
    void shouldReturnClaimValueInPounds_whenTotalClaimAmountAndInterestPresent() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .totalClaimAmount(new BigDecimal(1000))
            .totalInterest(new BigDecimal(10))
            .build();
        //When
        BigDecimal claimAmount = caseData.getClaimAmountInPounds();
        //Then
        assertThat(claimAmount).isEqualTo(new BigDecimal(1010).setScale(2));
    }

    @Test
    void shouldReturnTrue_whenRespondent2NotRespresentedUnspec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent2Represented(NO)
            .build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isTrue();
    }

    @Test
    void shouldReturnTrue_whenRespondent2NotRespresentedSpec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .specRespondent2Represented(NO)
            .build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isTrue();
    }

    @Test
    void shouldReturnFalse_whenRespondent2RespresentedUnspec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .respondent2Represented(YES)
            .build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isFalse();
    }

    @Test
    void shouldReturnFalse_whenRespondent2RespresentedSpec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .specRespondent2Represented(YES)
            .build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isFalse();
    }

    @Test
    void shouldReturnFalse_whenRespondent2RespresentedNullUnspec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder()
            .build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isFalse();
    }

    @Test
    void shouldReturnFalse_whenRespondent2RespresentedNullSpec() {
        //Given
        CaseData caseData = CaseDataBuilder.builder().build();
        //When
        boolean actual = caseData.isRespondent2NotRepresented();
        //Then
        assertThat(actual).isFalse();
    }

    @Nested
    class GetHearingLocationText {

        @Test
        void shouldReturnNull_whenHearingLocationIsNull() {
            CaseData caseData = CaseDataBuilder.builder().build();
            String actual = caseData.getHearingLocationText();

            assertNull(actual);
        }

        @Test
        void shouldReturnNull_whenHearingLocationValueIsNull() {
            CaseData caseData = CaseDataBuilder.builder()
                .hearingLocation(new DynamicList().setValue(DynamicListElement.EMPTY)).build();
            String actual = caseData.getHearingLocationText();

            assertNull(actual);
        }

        @Test
        void shouldExpectedString_whenHearingLocationValueLabelIsNotNull() {
            CaseData caseData = CaseDataBuilder.builder()
                .hearingLocation(new DynamicList().setValue(
                    DynamicListElement.dynamicElement("label"))).build();
            String actual = caseData.getHearingLocationText();

            assertEquals("label", actual);
        }

        @Test
        void shouldReturnTrueWhenRespondentSignSettlementAgreementIsNotNull() {

            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .caseDataLip(new CaseDataLiP().setRespondentSignSettlementAgreement(YesOrNo.NO))
                .build();

            //When
            boolean isRespondentSignSettlementAgreement = caseData.isRespondentRespondedToSettlementAgreement();

            //Then
            assertTrue(isRespondentSignSettlementAgreement);
        }
    }

    @Nested
    class JudgementByAdmissionConditions {

        @Test
        void shouldReturnTrueWhenWillThisAmountBePaidIsAfterCurrentDateAndFAPayImmediately() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(RespondentResponseTypeSpec.FULL_ADMISSION)
                .defenceAdmitPartPaymentTimeRouteRequired(RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY)
                .respondToClaimAdmitPartLRspec(new RespondToClaimAdmitPartLRspec()
                                                   .setWhenWillThisAmountBePaid(LocalDate.now().plusDays(1)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnTrueWhenFirstRepaymentDateIsAfterCurrentDateAndDefendantAcceptsSettlementAgreement() {
            //Given
            CaseDataLiP caseDataLiP = new CaseDataLiP()
                .setRespondentSignSettlementAgreement(YesOrNo.YES);

            CaseData caseData = CaseDataBuilder.builder()
                .caseDataLiP(caseDataLiP)
                .respondent1RepaymentPlan(new RepaymentPlanLRspec()
                                              .setFirstRepaymentDate(LocalDate.now().plusDays(1)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnTrueWhenSignSettlementAgreementDeadlineIsAfterCurrentDate() {
            //Given

            CaseData caseData = CaseDataBuilder.builder()
                .respondent1RespondToSettlementAgreementDeadline(LocalDateTime.now().plusDays(1))
                .respondent1RepaymentPlan(new RepaymentPlanLRspec()
                                              .setFirstRepaymentDate(LocalDate.now().plusDays(3)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnFalseWhenSignSettlementAgreementDeadlineIsBeforeCurrentDate() {
            //Given

            CaseData caseData = CaseDataBuilder.builder()
                .respondent1RespondToSettlementAgreementDeadline(LocalDateTime.now().minusDays(1))
                .respondent1RepaymentPlan(new RepaymentPlanLRspec()
                                              .setFirstRepaymentDate(LocalDate.now().plusDays(3)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertFalse(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnFalseWhenSignSettlementAgreementIsRejectedByDefendant() {
            //Given
            CaseDataLiP caseDataLiP = new CaseDataLiP()
                .setRespondentSignSettlementAgreement(YesOrNo.NO);

            CaseData caseData = CaseDataBuilder.builder()
                .caseDataLiP(caseDataLiP)
                .respondent1RepaymentPlan(new RepaymentPlanLRspec()
                                              .setFirstRepaymentDate(LocalDate.now().plusDays(1)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertFalse(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnFalseWhenFirstRepaymentDateIsBeforeCurrentDateAndDefendantAcceptsSettlementAgreement() {
            //Given
            CaseDataLiP caseDataLiP = new CaseDataLiP()
                .setRespondentSignSettlementAgreement(YesOrNo.YES);

            CaseData caseData = CaseDataBuilder.builder()
                .caseDataLiP(caseDataLiP)
                .respondent1RepaymentPlan(new RepaymentPlanLRspec()
                                              .setFirstRepaymentDate(LocalDate.now().minusDays(1)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertFalse(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnFalseWhenWillThisAmountBePaidIsBeforeCurrentDateAndDefendantAcceptsSettlementAgreement() {
            //Given
            CaseDataLiP caseDataLiP = new CaseDataLiP()
                .setRespondentSignSettlementAgreement(YesOrNo.YES);

            CaseData caseData = CaseDataBuilder.builder()
                .caseDataLiP(caseDataLiP)
                .respondToClaimAdmitPartLRspec(new RespondToClaimAdmitPartLRspec()
                                                   .setWhenWillThisAmountBePaid(LocalDate.now().minusDays(1)))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertFalse(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnTrueWhenBothDatesAreNull() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnTrueWhenCourtFavoursClaimantAndSetDateIsAfterCurrentDateAndSettlementAgreementSigned() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .applicant1RepaymentOptionForDefendantSpec(PaymentType.SET_DATE)
                .applicant1RequestedPaymentDateForDefendantSpec(new PaymentBySetDate()
                                                                    .setPaymentSetDate(LocalDate.now().plusDays(1)))
                .caseDataLiP(new CaseDataLiP()
                                 .setApplicant1LiPResponse(new ClaimantLiPResponse()
                                                            .setClaimantCourtDecision(RepaymentDecisionType.IN_FAVOUR_OF_CLAIMANT))
                                 .setRespondentSignSettlementAgreement(YES))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }

        @Test
        void shouldReturnTrueWhenCourtFavoursClaimantAndPayImmediatelyDateIsAfterCurrentDateAndSettlementAgreementSigned() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .applicant1RepaymentOptionForDefendantSpec(PaymentType.IMMEDIATELY)
                .applicant1SuggestPayImmediatelyPaymentDateForDefendantSpec(LocalDate.now().plusDays(1))
                .caseDataLiP(new CaseDataLiP()
                                 .setApplicant1LiPResponse(new ClaimantLiPResponse()
                                                            .setClaimantCourtDecision(RepaymentDecisionType.IN_FAVOUR_OF_CLAIMANT))
                                 .setRespondentSignSettlementAgreement(YES))
                .build();
            //When
            boolean isJudgementDateNotPermitted = caseData.isJudgementDateNotPermitted();
            //Then
            assertTrue(isJudgementDateNotPermitted);
        }
    }

    @Nested
    class GetAssignedTrack {

        @Test
        void shouldReturnExpectedAssignedTrack_whenAllocatedTrackIsDefined() {
            CaseData caseData = CaseDataBuilder.builder().allocatedTrack(FAST_CLAIM).build();
            assertEquals(FAST_CLAIM.name(), caseData.getAssignedTrack());
        }

        @Test
        void shouldReturnExpectedAssignedTrack_whenResponseClaimTrackIsDefined() {
            CaseData caseData = CaseDataBuilder.builder().responseClaimTrack(MULTI_CLAIM.name()).build();
            assertEquals(MULTI_CLAIM.name(), caseData.getAssignedTrack());
        }
    }

    @Nested
    class HWFType {
        @Test
        void shouldReturnTrueIfHWFTypeIsHearing() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hwfFeeType(FeeType.HEARING)
                .build();
            //When
            boolean isHWFTypeHearing = caseData.isHWFTypeHearing();
            //Then
            assertTrue(isHWFTypeHearing);
        }

        @Test
        void shouldReturnFalseIfHWFTypeIsNull() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .build();
            //When
            boolean isHWFTypeHearing = caseData.isHWFTypeHearing();
            //Then
            assertFalse(isHWFTypeHearing);
        }

        @Test
        void shouldReturnTrueIfHWFTypeIsClaimIssued() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hwfFeeType(FeeType.CLAIMISSUED)
                .build();
            //When
            boolean isHWFTypeClaimIssued = caseData.isHWFTypeClaimIssued();
            //Then
            assertTrue(isHWFTypeClaimIssued);
        }

        @Test
        void shouldReturnFalseIfHWFTypeIsNotClaimIssued() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hwfFeeType(FeeType.HEARING)
                .build();
            //When
            boolean isHWFTypeClaimIssued = caseData.isHWFTypeClaimIssued();
            //Then
            assertFalse(isHWFTypeClaimIssued);
        }
    }

    @Nested
    class CoSC {
        @Test
        void shouldReturnTrue_CoscCertExists() {
            CaseDocument caseDocument = new CaseDocument()
                .setDocumentType(DocumentType.CERTIFICATE_OF_DEBT_PAYMENT);
            CaseData caseData = CaseDataBuilder.builder()
                .systemGeneratedCaseDocuments(wrapElements(caseDocument))
                .build();
            assertTrue(caseData.hasCoscCert());
        }

        @Test
        void shouldReturnFalse_CoscCertDoesntExists() {
            CaseData caseData = CaseDataBuilder.builder().build();
            assertFalse(caseData.hasCoscCert());
        }
    }

    @Nested
    class AlreadyPaidAmountCheck {
        @Test
        void shouldReturnTrueIfPaidLessFullDefence() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(FULL_DEFENCE)
                .respondToClaim(new RespondToClaim()
                                    .setHowMuchWasPaid(new BigDecimal(1000))
                                    )
                .totalClaimAmount(new BigDecimal(1000))
                .build();
            //When
            boolean isPaidLessThanClaimAmount = caseData.isPaidLessThanClaimAmount();
            //Then
            assertTrue(isPaidLessThanClaimAmount);
        }

        @Test
        void shouldReturnTrueIfPaidLessPartAdmit() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
                .respondToAdmittedClaim(new RespondToClaim()
                                            .setHowMuchWasPaid(new BigDecimal(1000))
                                            )
                .totalClaimAmount(new BigDecimal(1000))
                .build();
            //When
            boolean isPaidLessThanClaimAmount = caseData.isPaidLessThanClaimAmount();
            //Then
            assertTrue(isPaidLessThanClaimAmount);
        }

        @Test
        void shouldReturnFalseIfFullAdmission() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(FULL_ADMISSION)
                .totalClaimAmount(new BigDecimal(1000))
                .build();
            //When
            boolean isPaidLessThanClaimAmount = caseData.isPaidLessThanClaimAmount();
            //Then
            assertFalse(isPaidLessThanClaimAmount);
        }

        @Test
        void shouldReturnTrueIfHearingFeePaymentStatusSuccess() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingFeePaymentDetails(new PaymentDetails().setStatus(SUCCESS))
                .build();
            //When
            boolean isHearingFeePaid = caseData.isHearingFeePaid();
            //Then
            assertTrue(isHearingFeePaid);
        }

        @Test
        void shouldReturnTrueIfHearingFeePaidWithHWF() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingHelpFeesReferenceNumber("hwf-ref")
                .feePaymentOutcomeDetails(
                    new FeePaymentOutcomeDetails()
                        .setHwfFullRemissionGrantedForHearingFee(YES))
                .applicant1Represented(NO)
                .respondent1Represented(NO)
                .build();
            //When
            boolean isHearingFeePaid = caseData.isHearingFeePaid();
            //Then
            assertTrue(isHearingFeePaid);
        }

        @Test
        void shouldReturnTrueIfHearingFeePaymentDoneWithHWFForAppRepresentedParties() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingHelpFeesReferenceNumber("hwf-ref")
                .feePaymentOutcomeDetails(
                    new FeePaymentOutcomeDetails()
                        .setHwfFullRemissionGrantedForHearingFee(YES))
                .respondent1Represented(YES)
                .build();
            //When
            boolean hearingFeePaymentDoneWithHWF = caseData.hearingFeePaymentDoneWithHWF();
            //Then
            assertTrue(hearingFeePaymentDoneWithHWF);
        }

        @Test
        void shouldReturnTrueIfHearingFeePaymentDoneWithHWFForRespRepresentedParties() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingHelpFeesReferenceNumber("hwf-ref")
                .feePaymentOutcomeDetails(
                    new FeePaymentOutcomeDetails()
                        .setHwfFullRemissionGrantedForHearingFee(YES))
                .applicant1Represented(YES)
                .build();
            //When
            boolean hearingFeePaymentDoneWithHWF = caseData.hearingFeePaymentDoneWithHWF();
            //Then
            assertTrue(hearingFeePaymentDoneWithHWF);
        }

        @Test
        void shouldReturnFalseIfHearingFeeHWFReferenceIsMissing() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .feePaymentOutcomeDetails(
                    new FeePaymentOutcomeDetails()
                        .setHwfFullRemissionGrantedForHearingFee(YES))
                .build();
            //When
            boolean hearingFeePaymentDoneWithHWF = caseData.hearingFeePaymentDoneWithHWF();
            //Then
            assertFalse(hearingFeePaymentDoneWithHWF);
        }

        @Test
        void shouldReturnFalseIfHearingFeeHWFOutcomeDetailsAreMissing() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingHelpFeesReferenceNumber("hwf-ref")
                .build();
            //When
            boolean hearingFeePaymentDoneWithHWF = caseData.hearingFeePaymentDoneWithHWF();
            //Then
            assertFalse(hearingFeePaymentDoneWithHWF);
        }

        @Test
        void shouldReturnFalseIfHearingFeeHWFRemissionOutcomeIsMissing() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingHelpFeesReferenceNumber("hwf-ref")
                .feePaymentOutcomeDetails(new FeePaymentOutcomeDetails())
                .build();
            //When
            boolean hearingFeePaymentDoneWithHWF = caseData.hearingFeePaymentDoneWithHWF();
            //Then
            assertFalse(hearingFeePaymentDoneWithHWF);
        }

        @Test
        void shouldReturnFalseIfHearingPaymentIsNotSuccess() {
            //Given
            CaseData caseData = CaseDataBuilder.builder()
                .hearingFeePaymentDetails(new PaymentDetails().setStatus(FAILED))
                .build();
            //When
            boolean isHearingFeePaid = caseData.isHearingFeePaid();
            //Then
            assertFalse(isHearingFeePaid);
        }

        @Test
        void shouldReturnFalseIfHearingPaymentIsNullAndNoHWF() {
            //Given
            CaseData caseData = CaseDataBuilder.builder().build();
            //When
            boolean isHearingFeePaid = caseData.isHearingFeePaid();
            //Then
            assertFalse(isHearingFeePaid);
        }
    }

    @ParameterizedTest
    @MethodSource("provideDocumentListTestData")
    void shouldReturnExpectedDocumentList(DocumentType documentType, List<Element<CaseDocument>> documentCollection, Optional<List<CaseDocument>> expected) {
        CaseData caseData = CaseDataBuilder.builder()
            .systemGeneratedCaseDocuments(documentCollection)
            .finalOrderDocumentCollection(documentCollection)
            .build();

        List<Element<CaseDocument>> documents = DocumentType.SDO_ORDER.equals(documentType)
            ? caseData.getSystemGeneratedCaseDocuments()
            : caseData.getFinalOrderDocumentCollection();

        Optional<List<CaseDocument>> result = caseData.getDocumentListByType(documents, documentType);
        assertThat(result).isEqualTo(expected);
    }

    private static Stream<Arguments> provideDocumentListTestData() {
        return Stream.of(
            Arguments.of(DocumentType.SDO_ORDER, new ArrayList<>(), Optional.empty()),
            Arguments.of(DocumentType.SDO_ORDER,
                         List.of(ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.DEFENCE_TRANSLATED_DOCUMENT))),
                         Optional.empty()
            ),
            Arguments.of(DocumentType.SDO_ORDER,
                         List.of(
                             ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.SDO_ORDER)),
                             ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.DEFENCE_TRANSLATED_DOCUMENT))
                         ),
                         Optional.of(List.of(new CaseDocument().setDocumentType(DocumentType.SDO_ORDER)))
            ),
            Arguments.of(DocumentType.JUDGE_FINAL_ORDER,
                         List.of(
                             ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.JUDGE_FINAL_ORDER))
                         ),
                         Optional.of(List.of(new CaseDocument().setDocumentType(DocumentType.JUDGE_FINAL_ORDER)))
            ),
            Arguments.of(DocumentType.JUDGE_FINAL_ORDER,
                         List.of(
                             ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.JUDGE_FINAL_ORDER)),
                             ElementUtils.element(new CaseDocument().setDocumentType(DocumentType.DEFENCE_TRANSLATED_DOCUMENT))
                         ),
                         Optional.of(List.of(new CaseDocument().setDocumentType(DocumentType.JUDGE_FINAL_ORDER)))
            )
        );
    }

    @Test
    void shouldReturnNullForDefaultObligationWAFlag() {
        // Given
        CaseData caseData = CaseDataBuilder.builder().build();

        // When
        ObligationWAFlag obligationWAFlag = caseData.getObligationWAFlag();

        // Then
        assertNull(obligationWAFlag);
    }

    @Test
    void shouldSetAndReturnObligationWAFlag() {
        // Given
        ObligationWAFlag expectedFlag = new ObligationWAFlag("Test", "Test", "1 January 2024");
        CaseData caseData = CaseDataBuilder.builder().obligationWAFlag(expectedFlag).build();

        // When
        ObligationWAFlag obligationWAFlag = caseData.getObligationWAFlag();

        // Then
        assertEquals(expectedFlag, obligationWAFlag);
    }

    @Test
    void shouldReturnNullWhenApplicantSolicitor1UserDetailsEmailIsNull() {
        CaseData caseData = CaseDataBuilder.builder().build();
        assertNull(caseData.getApplicantSolicitor1UserDetailsEmail());
    }

    @Test
    void shouldReturnApplicantSolicitor1UserDetailsEmail() {
        CaseData caseData = CaseDataBuilder.builder().applicantSolicitor1UserDetails(
            new IdamUserDetails().setEmail("test@test.com")
        ).build();
        assertEquals("test@test.com", caseData.getApplicantSolicitor1UserDetailsEmail());
    }

    @Test
    void shouldReturnNullEmailWhenApplicantSolicitor1UserDetailsIsNull() {
        CaseData caseData = CaseDataBuilder.builder().build();
        assertNull(caseData.getApplicantSolicitor1UserDetailsEmail());
    }

    @Test
    void shouldReturnClaimantUserDetailsEmail() {
        CaseData caseData = CaseDataBuilder.builder().claimantUserDetails(
            new IdamUserDetails().setEmail("test@test.com")
        ).build();
        assertEquals("test@test.com", caseData.getClaimantUserDetailsEmail());
    }

    @Test
    void shouldReturnNullEmailWhenClaimantUserDetailsIsNull() {
        CaseData caseData = CaseDataBuilder.builder().build();
        assertNull(caseData.getClaimantUserDetailsEmail());
    }

    @Test
    void shouldReturnRespondent1PartyEmail() {
        CaseData caseData = CaseDataBuilder.builder().respondent1(
            new Party().setPartyEmail("test@test.com")).build();
        assertEquals("test@test.com", caseData.getRespondent1PartyEmail());
    }

    @Test
    void shouldReturnNullEmailWhenRespondent1PartyIsNull() {
        CaseData caseData = CaseDataBuilder.builder().build();
        assertNull(caseData.getRespondent1PartyEmail());
    }

    @Test
    void shouldReturnRespondent2PartyEmail() {
        CaseData caseData = CaseDataBuilder.builder().respondent1(
            new Party().setPartyEmail("test@test.com")).build();
        assertEquals("test@test.com", caseData.getRespondent1PartyEmail());
    }

    @Test
    void shouldReturnNullEmailWhenRespondent2PartyIsNull() {
        CaseData caseData = CaseDataBuilder.builder().build();
        assertNull(caseData.getRespondent1PartyEmail());
    }

    @Nested
    @DisplayName("Current defendant helpers for LRVLR party structures")
    class CurrentDefendantHelpers {

        @Test
        void shouldTreatOneVOneAsRespondent1_whenIsRespondent2Unset() {
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(FULL_ADMISSION)
                .defenceAdmitPartPaymentTimeRouteRequired(RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY)
                .isRespondent1(YES)
                .build();

            assertThat(caseData.isCurrentDefendantRespondent2()).isFalse();
            assertThat(caseData.getCurrentDefendantClaimResponseTypeForSpec()).isEqualTo(FULL_ADMISSION);
            assertThat(caseData.getCurrentDefendantPaymentTimeRoute())
                .isEqualTo(RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY);
            assertThat(caseData.isPayImmediately()).isTrue();
        }

        @Test
        void shouldPreferRespondent1PaymentRoute_whenIsRespondent1AndGenericDiffers() {
            CaseData caseData = CaseDataBuilder.builder()
                .respondent1ClaimResponseTypeForSpec(PART_ADMISSION)
                .defenceAdmitPartPaymentTimeRouteRequired(RespondentResponsePartAdmissionPaymentTimeLRspec.BY_SET_DATE)
                .isRespondent1(YES)
                .build();
            caseData.setDefenceAdmitPartPaymentTimeRouteGeneric(
                RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY
            );
            caseData.setDefenceAdmitPartPaymentTimeRouteRequired2(
                RespondentResponsePartAdmissionPaymentTimeLRspec.SUGGESTION_OF_REPAYMENT_PLAN
            );

            assertThat(caseData.getCurrentDefendantPaymentTimeRoute())
                .isEqualTo(RespondentResponsePartAdmissionPaymentTimeLRspec.BY_SET_DATE);
            assertThat(caseData.isPayBySetDate()).isTrue();
            assertThat(caseData.isPayImmediately()).isFalse();
            assertThat(caseData.isPayByInstallment()).isFalse();
        }

        @Test
        void shouldUseRespondent2PaymentRoute_whenIsRespondent2() {
            CaseData caseData = CaseDataBuilder.builder()
                .respondent2(new PartyBuilder().individual().build())
                .respondent2SameLegalRepresentative(NO)
                .isRespondent2(YES)
                .build();
            caseData.setRespondent2ClaimResponseTypeForSpec(FULL_ADMISSION);
            caseData.setDefenceAdmitPartPaymentTimeRouteRequired(
                RespondentResponsePartAdmissionPaymentTimeLRspec.IMMEDIATELY
            );
            caseData.setDefenceAdmitPartPaymentTimeRouteRequired2(
                RespondentResponsePartAdmissionPaymentTimeLRspec.SUGGESTION_OF_REPAYMENT_PLAN
            );

            assertThat(caseData.isCurrentDefendantRespondent2()).isTrue();
            assertThat(caseData.getCurrentDefendantClaimResponseTypeForSpec()).isEqualTo(FULL_ADMISSION);
            assertThat(caseData.getCurrentDefendantPaymentTimeRoute())
                .isEqualTo(RespondentResponsePartAdmissionPaymentTimeLRspec.SUGGESTION_OF_REPAYMENT_PLAN);
            assertThat(caseData.isPayByInstallment()).isTrue();
            assertThat(caseData.isPayImmediately()).isFalse();
        }
    }
}
