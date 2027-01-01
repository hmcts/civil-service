package uk.gov.hmcts.reform.civil.service.bulkclaims;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.config.BulkClaimConfiguration;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtAddress;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtInterest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtParty;
import uk.gov.hmcts.reform.civil.model.interestcalc.InterestClaimFromType;
import uk.gov.hmcts.reform.civil.model.interestcalc.InterestClaimOptions;
import uk.gov.hmcts.reform.civil.model.interestcalc.SameRateInterestType;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.reform.civil.service.bulkclaims.SdtClaimToCaseDataMapper.DEFAULT_SOT_ROLE;

class SdtClaimToCaseDataMapperTest {

    private SdtClaimToCaseDataMapper mapper;

    @BeforeEach
    void setUp() {
        BulkClaimConfiguration config = new BulkClaimConfiguration();
        config.setDefaultOrganisationId("ORG-DEFAULT");
        config.setDefaultSolicitorEmail("default@example.com");
        mapper = new SdtClaimToCaseDataMapper(config);
    }

    @Test
    void shouldMapOneVOneClaimWithInterestAndCosts() {
        SdtClaimRequest request = baseRequest()
            .setReserveRightToClaimInterest(true)
            .setInterest(new SdtInterest()
                             .setDailyAmount(100.0)
                             .setOwedDate(LocalDate.of(2023, 10, 20)))
            .setSolicitorCost(500.0);

        CaseData caseData = mapper.map(request, "SDT-1", null, null);

        assertThat(caseData.getSdtRequestIdFromSdt()).isEqualTo("SDT-1");
        assertThat(caseData.getCaseAccessCategory()).isEqualTo(CaseCategory.SPEC_CLAIM);
        assertThat(caseData.getSolicitorReferences().getApplicantSolicitor1Reference()).isEqualTo("REF-1");
        assertThat(caseData.getApplicant1().getType()).isEqualTo(Party.Type.ORGANISATION);
        assertThat(caseData.getApplicant1().getOrganisationName()).isEqualTo("Bulk Claim Co");
        assertThat(caseData.getAddApplicant2()).isEqualTo(YesOrNo.NO);
        assertThat(caseData.getRespondent1().getType()).isEqualTo(Party.Type.INDIVIDUAL);
        assertThat(caseData.getRespondent1().getIndividualTitle()).isEqualTo("Sir");
        assertThat(caseData.getRespondent1().getIndividualFirstName()).isEqualTo("John");
        assertThat(caseData.getRespondent1().getIndividualLastName()).isEqualTo("Doe");
        assertThat(caseData.getAddRespondent2()).isEqualTo(YesOrNo.NO);
        assertThat(caseData.getSpecRespondent1Represented()).isEqualTo(YesOrNo.NO);
        assertThat(caseData.getTotalClaimAmount()).isEqualByComparingTo(new BigDecimal("879.89"));
        assertThat(caseData.getClaimInterest()).isEqualTo(YesOrNo.YES);
        assertThat(caseData.getInterestClaimOptions()).isEqualTo(InterestClaimOptions.SAME_RATE_INTEREST);
        assertThat(caseData.getInterestClaimFrom()).isEqualTo(InterestClaimFromType.FROM_A_SPECIFIC_DATE);
        assertThat(caseData.getInterestFromSpecificDate()).isEqualTo(LocalDate.of(2023, 10, 20));
        assertThat(caseData.getSameRateInterestSelection().getSameRateInterestType())
            .isEqualTo(SameRateInterestType.SAME_RATE_INTEREST_DIFFERENT_RATE);
        assertThat(caseData.getSameRateInterestSelection().getDifferentRate())
            .isEqualByComparingTo(new BigDecimal("1.00"));
        assertThat(caseData.getFixedCosts().getClaimFixedCosts()).isEqualTo(YesOrNo.YES);
        assertThat(caseData.getFixedCosts().getFixedCostAmount()).isEqualTo("500");
        assertThat(caseData.getUiStatementOfTruth().getName()).isEqualTo("Jane Signer");
        assertThat(caseData.getUiStatementOfTruth().getRole()).isEqualTo(DEFAULT_SOT_ROLE);
        assertThat(caseData.getApplicant1OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo("ORG-DEFAULT");
        assertThat(caseData.getApplicantSolicitor1UserDetails().getEmail()).isEqualTo("default@example.com");
        assertThat(caseData.getTimelineOfEvents()).hasSize(1);
        assertThat(caseData.getClaimAmountBreakup()).hasSize(1);
        // MoneyGBP field — store SDT claimAmount in pence
        assertThat(caseData.getClaimAmountBreakup().get(0).getValue().getClaimAmount())
            .isEqualByComparingTo(new BigDecimal("87989"));
        assertThat(caseData.getTotalClaimAmount()).isEqualByComparingTo(new BigDecimal("879.89"));
    }

    @Test
    void shouldMapOneVTwoAndPreferRequestOrgAndEmail() {
        SdtClaimRequest request = baseRequest()
            .setDefendant2(new SdtParty()
                               .setName("Dr James Cameron")
                               .setAddress(address("TW13 4DA")))
            .setOrganisationId("ORG-REQ")
            .setSolicitorEmail("sol@example.com");

        CaseData caseData = mapper.map(request, "SDT-2", "ignored@example.com", "ignored-org");

        assertThat(caseData.getAddRespondent2()).isEqualTo(YesOrNo.YES);
        assertThat(caseData.getRespondent2().getIndividualTitle()).isEqualTo("Dr");
        assertThat(caseData.getRespondent2().getIndividualFirstName()).isEqualTo("James");
        assertThat(caseData.getRespondent2().getIndividualLastName()).isEqualTo("Cameron");
        assertThat(caseData.getSpecRespondent2Represented()).isEqualTo(YesOrNo.NO);
        assertThat(caseData.getApplicant1OrganisationPolicy().getOrganisation().getOrganisationID())
            .isEqualTo("ORG-REQ");
        assertThat(caseData.getApplicantSolicitor1UserDetails().getEmail()).isEqualTo("sol@example.com");
        assertThat(caseData.getClaimInterest()).isEqualTo(YesOrNo.NO);
    }

    @Test
    void shouldSplitIndividualNames() {
        assertThat(SdtClaimToCaseDataMapper.splitIndividualName("Sir John Doe"))
            .isEqualTo(new SdtClaimToCaseDataMapper.IndividualName("Sir", "John", "Doe"));
        assertThat(SdtClaimToCaseDataMapper.splitIndividualName("Jane Doe"))
            .isEqualTo(new SdtClaimToCaseDataMapper.IndividualName(null, "Jane", "Doe"));
        assertThat(SdtClaimToCaseDataMapper.splitIndividualName("Madonna"))
            .isEqualTo(new SdtClaimToCaseDataMapper.IndividualName(null, null, "Madonna"));
    }

    private static SdtClaimRequest baseRequest() {
        return new SdtClaimRequest()
            .setClaimantReference("REF-1")
            .setBulkCustomerId("12345678")
            .setClaimAmount(87989.0)
            .setClaimant(new SdtParty()
                             .setName("Bulk Claim Co")
                             .setAddress(address("RG4 7AA")))
            .setDefendant1(new SdtParty()
                               .setName("Sir John Doe")
                               .setAddress(address("TW13 4DA")))
            .setReserveRightToClaimInterest(false)
            .setParticulars("Particulars of claim")
            .setSotSignatureName("Jane Signer");
    }

    private static SdtAddress address(String postcode) {
        return new SdtAddress()
            .setAddressLine1("1 High Street")
            .setAddressLine2("Town")
            .setPostTown("City")
            .setPostCode(postcode);
    }
}
