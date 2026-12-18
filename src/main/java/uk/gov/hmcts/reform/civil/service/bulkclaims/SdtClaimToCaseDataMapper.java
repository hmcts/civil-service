package uk.gov.hmcts.reform.civil.service.bulkclaims;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.ccd.model.Organisation;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.config.BulkClaimConfiguration;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.model.Address;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.ClaimAmountBreakup;
import uk.gov.hmcts.reform.civil.model.ClaimAmountBreakupDetails;
import uk.gov.hmcts.reform.civil.model.CorrectEmail;
import uk.gov.hmcts.reform.civil.model.FixedCosts;
import uk.gov.hmcts.reform.civil.model.IdamUserDetails;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.civil.model.SolicitorReferences;
import uk.gov.hmcts.reform.civil.model.StatementOfTruth;
import uk.gov.hmcts.reform.civil.model.TimelineOfEventDetails;
import uk.gov.hmcts.reform.civil.model.TimelineOfEvents;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtAddress;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtClaimRequest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtInterest;
import uk.gov.hmcts.reform.civil.model.bulkclaims.sdt.SdtParty;
import uk.gov.hmcts.reform.civil.model.interestcalc.InterestClaimFromType;
import uk.gov.hmcts.reform.civil.model.interestcalc.InterestClaimOptions;
import uk.gov.hmcts.reform.civil.model.interestcalc.InterestClaimUntilType;
import uk.gov.hmcts.reform.civil.model.interestcalc.SameRateInterestSelection;
import uk.gov.hmcts.reform.civil.model.interestcalc.SameRateInterestType;
import uk.gov.hmcts.reform.civil.utils.MonetaryConversions;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

import static uk.gov.hmcts.reform.civil.enums.YesOrNo.NO;
import static uk.gov.hmcts.reform.civil.enums.YesOrNo.YES;

/**
 * Maps CBUS G1 ClaimRequest → CCD CaseData for CREATE_CLAIM_SPEC.
 */
@Component
public class SdtClaimToCaseDataMapper {

    public static final String DEFAULT_SOT_ROLE = "Bulk Claimant";
    public static final String DEFAULT_BREAKUP_REASON = "Bulk claim amount";
    public static final String APPLICANT_SOLICITOR_ROLE = "[APPLICANTSOLICITORONE]";

    private final BulkClaimConfiguration bulkClaimConfiguration;

    public SdtClaimToCaseDataMapper(BulkClaimConfiguration bulkClaimConfiguration) {
        this.bulkClaimConfiguration = bulkClaimConfiguration;
    }

    public CaseData map(SdtClaimRequest request, String sdtRequestId, String solicitorEmail, String organisationId) {
        BigDecimal totalClaimAmountPounds = penniesToPounds(request.getClaimAmount());
        boolean hasDefendant2 = request.getDefendant2() != null && StringUtils.isNotBlank(request.getDefendant2().getName());
        boolean claimInterest = Boolean.TRUE.equals(request.getReserveRightToClaimInterest());
        LocalDate timelineDate = resolveTimelineDate(request);

        CaseData.CaseDataBuilder<?, ?> builder = CaseData.builder()
            .sdtRequestIdFromSdt(sdtRequestId)
            .bulkCustomerId(request.getBulkCustomerId())
            .caseAccessCategory(CaseCategory.SPEC_CLAIM)
            .solicitorReferences(new SolicitorReferences()
                                     .setApplicantSolicitor1Reference(request.getClaimantReference()))
            .applicant1(toOrganisationParty(request.getClaimant()))
            .addApplicant2(NO)
            .applicantSolicitor1CheckEmail(new CorrectEmail().setCorrect(NO))
            .applicantSolicitor1UserDetails(new IdamUserDetails().setEmail(resolveEmail(request, solicitorEmail)))
            .applicant1OrganisationPolicy(organisationPolicy(resolveOrganisationId(request, organisationId)))
            .specApplicantCorrespondenceAddressRequired(NO)
            .respondent1(toIndividualParty(request.getDefendant1()))
            .specRespondent1Represented(NO)
            .addRespondent2(hasDefendant2 ? YES : NO)
            .detailsOfClaim(StringUtils.defaultIfBlank(request.getParticulars(), "Particulars"))
            .timelineOfEvents(List.of(new TimelineOfEvents(
                new TimelineOfEventDetails(
                    timelineDate,
                    StringUtils.defaultIfBlank(request.getParticulars(), "Bulk claim")
                ),
                null
            )))
            // CCD ClaimAmountBreakup.claimAmount is MoneyGBP (pence), not pounds.
            .claimAmountBreakup(List.of(new ClaimAmountBreakup(
                new ClaimAmountBreakupDetails(toPenniesBigDecimal(request.getClaimAmount()), DEFAULT_BREAKUP_REASON),
                null
            )))
            .claimInterest(claimInterest ? YES : NO)
            .uiStatementOfTruth(new StatementOfTruth()
                                    .setName(StringUtils.defaultIfBlank(request.getSotSignatureName(), "Bulk Claimant"))
                                    .setRole(StringUtils.defaultIfBlank(
                                        request.getSotSignatureRole(),
                                        DEFAULT_SOT_ROLE
                                    )))
            .totalClaimAmount(totalClaimAmountPounds);

        if (hasDefendant2) {
            builder.respondent2(toIndividualParty(request.getDefendant2()))
                .specRespondent2Represented(NO);
        }

        if (claimInterest) {
            applyInterest(builder, request.getInterest());
        }

        if (request.getSolicitorCost() != null && request.getSolicitorCost() > 0) {
            builder.fixedCosts(new FixedCosts()
                                   .setClaimFixedCosts(YES)
                                   .setFixedCostAmount(toPenniesString(request.getSolicitorCost())));
        } else {
            // claimFixedCosts is mandatory on CREATE_CLAIM_SPEC complex type.
            builder.fixedCosts(new FixedCosts().setClaimFixedCosts(NO));
        }

        return builder.build();
    }

    private void applyInterest(CaseData.CaseDataBuilder<?, ?> builder, SdtInterest interest) {
        // Spec CREATE_CLAIM_SPEC makes interest options/from mandatory when claimInterest=Yes.
        builder.interestClaimOptions(InterestClaimOptions.SAME_RATE_INTEREST)
            .interestClaimFrom(InterestClaimFromType.FROM_A_SPECIFIC_DATE)
            .interestClaimUntil(InterestClaimUntilType.UNTIL_CLAIM_SUBMIT_DATE);

        LocalDate owedDate = interest != null && interest.getOwedDate() != null
            ? interest.getOwedDate()
            : LocalDate.now();
        builder.interestFromSpecificDate(owedDate)
            .interestFromSpecificDateDescription("Bulk claim interest from owed date");

        BigDecimal differentRate = interest != null && interest.getDailyAmount() != null
            ? penniesToPounds(interest.getDailyAmount())
            : BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        builder.sameRateInterestSelection(new SameRateInterestSelection(
            SameRateInterestType.SAME_RATE_INTEREST_DIFFERENT_RATE,
            differentRate,
            "Bulk claim daily interest"
        ));
    }

    static BigDecimal toPenniesBigDecimal(Double amountInPennies) {
        if (amountInPennies == null) {
            return BigDecimal.ZERO.setScale(0, RoundingMode.UNNECESSARY);
        }
        return BigDecimal.valueOf(amountInPennies).setScale(0, RoundingMode.HALF_UP);
    }

    private OrganisationPolicy organisationPolicy(String organisationId) {
        OrganisationPolicy policy = new OrganisationPolicy()
            .setOrgPolicyCaseAssignedRole(APPLICANT_SOLICITOR_ROLE);
        // CCD strips empty Organisation; case assignment / payment then NPE on getOrganisation().
        if (StringUtils.isNotBlank(organisationId)) {
            policy.setOrganisation(new Organisation().setOrganisationID(organisationId));
        }
        return policy;
    }

    private String resolveEmail(SdtClaimRequest request, String solicitorEmail) {
        if (StringUtils.isNotBlank(request.getSolicitorEmail())) {
            return request.getSolicitorEmail();
        }
        if (StringUtils.isNotBlank(solicitorEmail)) {
            return solicitorEmail;
        }
        return bulkClaimConfiguration.getDefaultSolicitorEmail();
    }

    private String resolveOrganisationId(SdtClaimRequest request, String organisationId) {
        if (StringUtils.isNotBlank(request.getOrganisationId())) {
            return request.getOrganisationId();
        }
        if (StringUtils.isNotBlank(organisationId)) {
            return organisationId;
        }
        return bulkClaimConfiguration.getDefaultOrganisationId();
    }

    private static LocalDate resolveTimelineDate(SdtClaimRequest request) {
        if (request.getInterest() != null && request.getInterest().getOwedDate() != null) {
            return request.getInterest().getOwedDate();
        }
        return LocalDate.now();
    }

    static Party toOrganisationParty(SdtParty party) {
        String name = party != null ? party.getName() : null;
        return new Party()
            .setType(Party.Type.ORGANISATION)
            .setOrganisationName(name)
            .setBulkClaimPartyName(name)
            .setPrimaryAddress(toAddress(party != null ? party.getAddress() : null));
    }

    static Party toIndividualParty(SdtParty party) {
        IndividualName name = splitIndividualName(party != null ? party.getName() : null);
        return new Party()
            .setType(Party.Type.INDIVIDUAL)
            .setIndividualTitle(name.title())
            .setIndividualFirstName(name.firstName())
            .setIndividualLastName(name.lastName())
            .setBulkClaimPartyName(party != null ? party.getName() : null)
            .setPrimaryAddress(toAddress(party != null ? party.getAddress() : null));
    }

    static Address toAddress(SdtAddress address) {
        if (address == null) {
            return null;
        }
        return new Address(
            address.getAddressLine1(),
            address.getAddressLine2(),
            address.getAddressLine3(),
            address.getPostTown(),
            null,
            null,
            address.getPostCode()
        );
    }

    static IndividualName splitIndividualName(String fullName) {
        if (StringUtils.isBlank(fullName)) {
            return new IndividualName(null, null, "Unknown");
        }
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) {
            return new IndividualName(null, null, parts[0]);
        }
        if (parts.length == 2) {
            return new IndividualName(null, parts[0], parts[1]);
        }
        String title = parts[0];
        String lastName = parts[parts.length - 1];
        String firstName = String.join(" ", java.util.Arrays.copyOfRange(parts, 1, parts.length - 1));
        return new IndividualName(title, firstName, lastName);
    }

    static BigDecimal penniesToPounds(Double amountInPennies) {
        if (amountInPennies == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        }
        return MonetaryConversions.penniesToPounds(BigDecimal.valueOf(amountInPennies));
    }

    static String toPenniesString(Double amountInPennies) {
        return BigDecimal.valueOf(amountInPennies).setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    record IndividualName(String title, String firstName, String lastName) {
    }
}
