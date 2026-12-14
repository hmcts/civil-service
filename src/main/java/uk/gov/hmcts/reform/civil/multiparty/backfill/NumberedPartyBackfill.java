package uk.gov.hmcts.reform.civil.multiparty.backfill;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import uk.gov.hmcts.reform.civil.enums.CaseCategory;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseType;
import uk.gov.hmcts.reform.civil.enums.RespondentResponseTypeSpec;
import uk.gov.hmcts.reform.civil.enums.YesOrNo;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.IdamUserDetails;
import uk.gov.hmcts.reform.civil.model.Party;
import uk.gov.hmcts.reform.ccd.model.OrganisationPolicy;
import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.model.Online;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.ParticipationBuilder;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyType;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.model.Stay;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Builds the new model's rows for a live case from its numbered fields (CFTD-114). Parties come from
 * {@code applicant1/2} and {@code respondent1/2}, keyed by their existing {@code partyID}; representatives from the
 * organisation policies; each position's state from the CCD state and that party's own response fields.
 *
 * <p>A 2v1 case becomes one claim with two claimants, unless the defendant answered the claimants differently: a
 * response belongs to a position, so a defendant who gave two answers is on two claims (CPR 7.3 lets one claim form
 * start several).
 */
public final class NumberedPartyBackfill {

    private static final Set<CaseState> CASE_MANAGEMENT = EnumSet.of(CaseState.JUDICIAL_REFERRAL,
        CaseState.CASE_PROGRESSION, CaseState.HEARING_READINESS, CaseState.PREPARE_FOR_HEARING_CONDUCT_HEARING,
        CaseState.DECISION_OUTCOME);

    /** CCD states in which the claim details have been notified, so every defendant has been served. */
    private static final Set<CaseState> SERVED = EnumSet.of(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT,
        CaseState.AWAITING_APPLICANT_INTENTION);

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public NumberedPartyBackfill(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public CaseParticipation backfill(long caseReference, CaseData data, CaseState ccdState, LocalDateTime now) {
        ParticipationBuilder b = ParticipationBuilder.forCase(caseReference, now);
        PartyEntity applicant1 = party(b, data.getApplicant1(), LegacySlot.APPLICANT_1);
        Optional.ofNullable(data.getClaimantUserDetails()).map(IdamUserDetails::getId)
            .ifPresent(applicant1::setIdamUserId);
        PartyEntity applicant2 = data.getAddApplicant2() == YesOrNo.YES && data.getApplicant2() != null
            ? party(b, data.getApplicant2(), LegacySlot.APPLICANT_2) : null;
        PartyEntity respondent1 = party(b, data.getRespondent1(), LegacySlot.RESPONDENT_1);
        Optional.ofNullable(data.getDefendantUserDetails()).map(IdamUserDetails::getId)
            .ifPresent(respondent1::setIdamUserId);
        PartyEntity respondent2 = data.getRespondent2() != null
            ? party(b, data.getRespondent2(), LegacySlot.RESPONDENT_2) : null;

        boolean specified = data.getCaseAccessCategory() == CaseCategory.SPEC_CLAIM;
        ClaimCategory category = specified ? ClaimCategory.SPECIFIED : ClaimCategory.UNSPECIFIED;
        String amount = specified && data.getTotalClaimAmount() != null
            ? data.getTotalClaimAmount().toPlainString() : null;

        List<ClaimEntity> claims = new ArrayList<>();
        if (applicant2 != null && answeredClaimantsDifferently(data, specified)) {
            ClaimEntity first = b.claim(category, amount, "Claim by " + applicant1.displayName());
            ClaimEntity second = b.claim(category, amount, "Claim by " + applicant2.displayName());
            b.claimant(first, applicant1);
            b.claimant(second, applicant2);
            defendant(b, first, respondent1, data, ccdState, 1, response(data, specified, 1));
            defendant(b, second, respondent1, data, ccdState, 1, response(data, specified, 3));
            claims.add(first);
            claims.add(second);
        } else {
            ClaimEntity claim = b.claim(category, amount, null);
            b.claimant(claim, applicant1);
            if (applicant2 != null) {
                b.claimant(claim, applicant2);
            }
            defendant(b, claim, respondent1, data, ccdState, 1, response(data, specified, 1));
            if (respondent2 != null) {
                defendant(b, claim, respondent2, data, ccdState, 2, response(data, specified, 2));
            }
            claims.add(claim);
        }
        claims.forEach(claim -> claim.setIssuedOn(data.getIssueDate()).setState(claimState(ccdState)));

        representation(b, data, claims, applicant1, applicant2, respondent1, respondent2);

        CaseParticipation c = b.build();
        if (ccdState == CaseState.PROCEEDS_IN_HERITAGE_SYSTEM) {
            c.caseRecord().setOnline(Online.OFFLINE).setOfflineReason("Offline before backfill");
        }
        if (ccdState == CaseState.CASE_STAYED) {
            claims.forEach(claim -> claim.setStay(Stay.STAYED));
        }
        endIfFinished(c, ccdState, now);
        return c;
    }

    private void defendant(ParticipationBuilder b, ClaimEntity claim, PartyEntity party, CaseData data,
                           CaseState ccdState, int number, ResponseType response) {
        ClaimPartyEntity position = b.addPosition(claim, party, Capacity.DEFENDANT, PositionState.NOT_SERVED);
        boolean responded = response != null;
        position.setResponseType(response)
            .setResponded(number == 1 ? data.getRespondent1ResponseDate() : data.getRespondent2ResponseDate())
            .setAcknowledged(number == 1 ? data.getRespondent1AcknowledgeNotificationDate()
                : data.getRespondent2AcknowledgeNotificationDate())
            .setExtensionAgreed(number == 1 ? data.getRespondent1TimeExtensionDate()
                : data.getRespondent2TimeExtensionDate())
            .setClaimFormServed(data.getClaimNotificationDate());
        // with one firm for both defendants Civil keeps a single deadline, on respondent 1
        LocalDateTime responseDeadline = number == 1 ? data.getRespondent1ResponseDeadline()
            : Optional.ofNullable(data.getRespondent2ResponseDeadline()).orElse(data.getRespondent1ResponseDeadline());

        if (CASE_MANAGEMENT.contains(ccdState) || ccdState == CaseState.IN_MEDIATION) {
            position.setState(proceededAgainst(data, number) ? PositionState.PROCEEDING : PositionState.ENDED);
            if (position.getState() == PositionState.ENDED) {
                position.setOutcome(Outcome.NOT_PURSUED).setClaimantDecision(ClaimantDecision.NOT_PROCEED);
            } else {
                position.setClaimantDecision(ClaimantDecision.PROCEED);
            }
            return;
        }
        if (responded) {
            position.setState(PositionState.AWAITING_CLAIMANT_DECISION).setDeadline(data.getApplicant1ResponseDeadline());
        } else if (ccdState == CaseState.AWAITING_CASE_DETAILS_NOTIFICATION) {
            position.setState(PositionState.AWAITING_PARTICULARS).setDeadline(data.getClaimDetailsNotificationDeadline());
        } else if (responseDeadline != null || SERVED.contains(ccdState)) {
            position.setState(PositionState.AWAITING_RESPONSE).setDeadline(responseDeadline);
        } else {
            position.setState(PositionState.NOT_SERVED).setDeadline(data.getClaimNotificationDeadline());
        }
    }

    /** The claimant's per-defendant (1v2) proceed decision, where one was recorded. */
    private static boolean proceededAgainst(CaseData data, int number) {
        YesOrNo decision = number == 1
            ? data.getApplicant1ProceedWithClaimAgainstRespondent1MultiParty1v2()
            : data.getApplicant1ProceedWithClaimAgainstRespondent2MultiParty1v2();
        return decision != YesOrNo.NO;
    }

    /** Response 1 and 2 are each defendant's; response 3 is respondent 1's answer to applicant 2 (2v1). */
    private static ResponseType response(CaseData data, boolean specified, int which) {
        if (specified) {
            RespondentResponseTypeSpec type = switch (which) {
                case 1 -> Optional.ofNullable(data.getClaimant1ClaimResponseTypeForSpec())
                    .orElse(data.getRespondent1ClaimResponseTypeForSpec());
                case 2 -> data.getRespondent2ClaimResponseTypeForSpec();
                default -> data.getClaimant2ClaimResponseTypeForSpec();
            };
            return type == null ? null : switch (type) {
                case FULL_DEFENCE, COUNTER_CLAIM -> ResponseType.FULL_DEFENCE;
                case PART_ADMISSION -> ResponseType.PART_ADMISSION;
                case FULL_ADMISSION -> ResponseType.FULL_ADMISSION;
            };
        }
        RespondentResponseType type = switch (which) {
            case 1 -> data.getRespondent1ClaimResponseType();
            case 2 -> data.getRespondent2ClaimResponseType();
            default -> data.getRespondent1ClaimResponseTypeToApplicant2();
        };
        return type == null ? null : switch (type) {
            case FULL_DEFENCE, COUNTER_CLAIM -> ResponseType.FULL_DEFENCE;
            case PART_ADMISSION -> ResponseType.PART_ADMISSION;
            case FULL_ADMISSION -> ResponseType.FULL_ADMISSION;
        };
    }

    private static boolean answeredClaimantsDifferently(CaseData data, boolean specified) {
        if (specified) {
            return data.getDefendantSingleResponseToBothClaimants() == YesOrNo.NO
                && data.getClaimant1ClaimResponseTypeForSpec() != data.getClaimant2ClaimResponseTypeForSpec();
        }
        return data.getRespondent1ClaimResponseTypeToApplicant2() != null
            && data.getRespondent1ClaimResponseTypeToApplicant2() != data.getRespondent1ClaimResponseType();
    }

    private static ClaimState claimState(CaseState ccdState) {
        if (ccdState == CaseState.PENDING_CASE_ISSUED) {
            return ClaimState.PENDING_ISSUE;
        }
        if (ccdState == CaseState.IN_MEDIATION) {
            return ClaimState.IN_MEDIATION;
        }
        return CASE_MANAGEMENT.contains(ccdState) ? ClaimState.CASE_MANAGEMENT : ClaimState.ISSUED;
    }

    private static void endIfFinished(CaseParticipation c, CaseState ccdState, LocalDateTime now) {
        Outcome outcome = switch (ccdState) {
            case CASE_SETTLED -> Outcome.SETTLED;
            case CASE_DISCONTINUED -> Outcome.DISCONTINUED;
            case CASE_DISMISSED -> Outcome.DISMISSED;
            case CLOSED, All_FINAL_ORDERS_ISSUED -> Outcome.JUDGMENT;
            default -> null;
        };
        if (outcome == null) {
            return;
        }
        c.claims().forEach(claim -> claim.setState(ClaimState.ENDED).setOutcome(outcome));
        c.positions().forEach(position -> position.setState(PositionState.ENDED).setOutcome(outcome)
            .setOutcomeDate(now).setDeadline(null));
    }

    private void representation(ParticipationBuilder b, CaseData data, List<ClaimEntity> claims,
                                PartyEntity applicant1, PartyEntity applicant2, PartyEntity respondent1,
                                PartyEntity respondent2) {
        ClaimEntity[] all = claims.toArray(ClaimEntity[]::new);
        organisationId(data.getApplicant1OrganisationPolicy()).ifPresent(org -> {
            AgentEntity firm = b.representative(firmName(org), org);
            if (applicant2 == null) {
                b.appoint(firm, applicant1, all);
            } else {
                b.appoint(firm, b.group("Claimants represented by " + firm.getName(),
                    List.of(applicant1, applicant2)), all);
            }
        });
        Optional<String> firstOrg = data.getRespondent1Represented() == YesOrNo.NO
            ? Optional.empty() : organisationId(data.getRespondent1OrganisationPolicy());
        if (respondent2 != null && data.getRespondent2SameLegalRepresentative() == YesOrNo.YES
            && firstOrg.isPresent()) {
            AgentEntity firm = b.representative(firmName(firstOrg.get()), firstOrg.get());
            b.appoint(firm, b.group("Defendants represented by " + firm.getName(),
                List.of(respondent1, respondent2)), all);
            return;
        }
        firstOrg.ifPresent(org -> b.appoint(b.representative(firmName(org), org), respondent1, all));
        if (respondent2 != null && data.getRespondent2Represented() != YesOrNo.NO) {
            organisationId(data.getRespondent2OrganisationPolicy())
                .ifPresent(org -> b.appoint(b.representative(firmName(org), org), respondent2, all));
        }
    }

    private static Optional<String> organisationId(OrganisationPolicy policy) {
        return Optional.ofNullable(policy)
            .map(OrganisationPolicy::getOrganisation)
            .map(organisation -> organisation.getOrganisationID())
            .filter(id -> !id.isBlank());
    }

    /** The firm's name is in PRD, not the case; the PoC records the id and names it from that. */
    private static String firmName(String organisationId) {
        return "Organisation " + organisationId;
    }

    private PartyEntity party(ParticipationBuilder b, Party source, LegacySlot slot) {
        PartyEntity party = new PartyEntity()
            .setPartyType(PartyType.valueOf(source.getType().name()))
            .setLegacySlot(slot)
            .setLegacyPartyId(source.getPartyID())
            .setEmail(source.getPartyEmail())
            .setPhone(source.getPartyPhone());
        switch (source.getType()) {
            case INDIVIDUAL -> party.setTitle(source.getIndividualTitle())
                .setFirstName(source.getIndividualFirstName())
                .setLastName(source.getIndividualLastName())
                .setDateOfBirth(source.getIndividualDateOfBirth());
            case SOLE_TRADER -> party.setTitle(source.getSoleTraderTitle())
                .setFirstName(source.getSoleTraderFirstName())
                .setLastName(source.getSoleTraderLastName())
                .setTradingAs(source.getSoleTraderTradingAs())
                .setDateOfBirth(source.getSoleTraderDateOfBirth());
            case COMPANY -> party.setOrganisationName(source.getCompanyName());
            case ORGANISATION -> party.setOrganisationName(source.getOrganisationName());
            default -> throw new IllegalStateException("Unknown party type " + source.getType());
        }
        if (source.getPrimaryAddress() != null) {
            party.setAddress(objectMapper.convertValue(source.getPrimaryAddress(), MAP));
        }
        return b.addParty(party);
    }
}
