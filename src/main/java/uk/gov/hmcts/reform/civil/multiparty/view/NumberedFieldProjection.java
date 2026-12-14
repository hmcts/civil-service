package uk.gov.hmcts.reform.civil.multiparty.view;

import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Projects the new tables back into the numbered fields ({@code applicant1}, {@code respondent2}...) for cases that fit
 * the four shapes Civil supports today, so existing handlers, the CCD definition and Elasticsearch keep working while
 * both models exist.
 *
 * <p>The tables are the source for identity, representation and response fields; every other field already in the
 * blob (flags, unavailable dates, DQs...) is left as it was. A case that does not fit (more than two parties on a side,
 * two of each, or a Part 20 claim) is left untouched and marked with {@code mpBeyondNumberedModel}.
 */
public final class NumberedFieldProjection {

    public static final String BEYOND_NUMBERED_MODEL = "mpBeyondNumberedModel";

    private NumberedFieldProjection() {
    }

    /** The slot each party would take, if the case fits the numbered model. */
    public static Optional<Map<LegacySlot, ClaimPartyEntity>> slots(CaseParticipation c) {
        if (c.claims().size() != 1) {
            return Optional.empty();
        }
        ClaimEntity claim = c.claims().getFirst();
        List<ClaimPartyEntity> claimants = c.positionsOn(claim.getId(), uk.gov.hmcts.reform.civil.multiparty.model
            .Capacity.CLAIMANT);
        List<ClaimPartyEntity> defendants = c.positionsOn(claim.getId(), uk.gov.hmcts.reform.civil.multiparty.model
            .Capacity.DEFENDANT);
        boolean fits = claimants.size() == 1 && (defendants.size() == 1 || defendants.size() == 2)
            || claimants.size() == 2 && defendants.size() == 1;
        if (!fits) {
            return Optional.empty();
        }
        Map<LegacySlot, ClaimPartyEntity> slots = new EnumMap<>(LegacySlot.class);
        place(c, claimants, slots, LegacySlot.APPLICANT_1, LegacySlot.APPLICANT_2);
        place(c, defendants, slots, LegacySlot.RESPONDENT_1, LegacySlot.RESPONDENT_2);
        return Optional.of(slots);
    }

    public static Map<String, Object> project(CaseParticipation c, Map<String, Object> blob, LocalDateTime now) {
        Map<String, Object> out = new LinkedHashMap<>(blob);
        Optional<Map<LegacySlot, ClaimPartyEntity>> fitted = slots(c);
        if (fitted.isEmpty()) {
            out.put(BEYOND_NUMBERED_MODEL, "Yes");
            return out;
        }
        Map<LegacySlot, ClaimPartyEntity> slots = fitted.get();
        final ClaimEntity claim = c.claims().getFirst();
        slots.forEach((slot, position) -> out.put(slot.field(),
            partyFields(c.party(position.getPartyId()), asMap(blob.get(slot.field())))));

        out.put("addApplicant2", yesNo(slots.containsKey(LegacySlot.APPLICANT_2)));
        out.put("addRespondent2", yesNo(slots.containsKey(LegacySlot.RESPONDENT_2)));
        Optional<AgentEntity> applicantRep = representative(c, slots.get(LegacySlot.APPLICANT_1), now);
        Optional<AgentEntity> firstRep = representative(c, slots.get(LegacySlot.RESPONDENT_1), now);
        out.put("applicant1Represented", yesNo(applicantRep.isPresent()));
        out.put("respondent1Represented", yesNo(firstRep.isPresent()));
        applicantRep.ifPresent(rep -> out.put("applicant1OrganisationPolicy",
            organisationPolicy(blob.get("applicant1OrganisationPolicy"), rep, "[APPLICANTSOLICITORONE]")));
        firstRep.ifPresent(rep -> out.put("respondent1OrganisationPolicy",
            organisationPolicy(blob.get("respondent1OrganisationPolicy"), rep, "[RESPONDENTSOLICITORONE]")));

        if (slots.containsKey(LegacySlot.RESPONDENT_2)) {
            Optional<AgentEntity> secondRep = representative(c, slots.get(LegacySlot.RESPONDENT_2), now);
            out.put("respondent2Represented", yesNo(secondRep.isPresent()));
            boolean same = firstRep.isPresent() && secondRep.isPresent()
                && firstRep.get().getId().equals(secondRep.get().getId());
            out.put("respondent2SameLegalRepresentative", yesNo(same));
            secondRep.ifPresent(rep -> out.put("respondent2OrganisationPolicy",
                organisationPolicy(blob.get("respondent2OrganisationPolicy"), rep,
                    same ? "[RESPONDENTSOLICITORONE]" : "[RESPONDENTSOLICITORTWO]")));
        }

        responses(claim, slots, out);
        return out;
    }

    private static void responses(ClaimEntity claim, Map<LegacySlot, ClaimPartyEntity> slots,
                                  Map<String, Object> out) {
        boolean specified = claim.getCategory() == ClaimCategory.SPECIFIED;
        for (LegacySlot slot : List.of(LegacySlot.RESPONDENT_1, LegacySlot.RESPONDENT_2)) {
            ClaimPartyEntity position = slots.get(slot);
            if (position == null) {
                continue;
            }
            if (position.getDeadline() != null) {
                out.put(slot.field() + "ResponseDeadline", position.getDeadline().toString());
            }
            if (position.getResponseType() != null) {
                out.put(slot.field() + (specified ? "ClaimResponseTypeForSpec" : "ClaimResponseType"),
                    legacyResponseType(position.getResponseType()));
                out.put(slot.field() + "ResponseDate", position.getResponded().toString());
            }
        }
    }

    /**
     * {@code RespondentResponseType} and {@code RespondentResponseTypeSpec} share these names.
     */
    static String legacyResponseType(ResponseType type) {
        return switch (type) {
            case FULL_DEFENCE, STATES_PAID -> "FULL_DEFENCE";
            case PART_ADMISSION -> "PART_ADMISSION";
            case FULL_ADMISSION -> "FULL_ADMISSION";
        };
    }

    /**
     * The party in Civil's {@code Party} JSON shape, on top of whatever the blob already holds for that slot.
     */
    static Map<String, Object> partyFields(PartyEntity party, Map<String, Object> existing) {
        Map<String, Object> out = new LinkedHashMap<>(existing);
        out.put("partyID", Objects.requireNonNullElse(party.getLegacyPartyId(), party.getId().toString()));
        out.put("type", party.getPartyType().name());
        switch (party.getPartyType()) {
            case INDIVIDUAL -> {
                putIfSet(out, "individualTitle", party.getTitle());
                out.put("individualFirstName", party.getFirstName());
                out.put("individualLastName", party.getLastName());
                putIfSet(out, "individualDateOfBirth", party.getDateOfBirth());
            }
            case SOLE_TRADER -> {
                putIfSet(out, "soleTraderTitle", party.getTitle());
                out.put("soleTraderFirstName", party.getFirstName());
                out.put("soleTraderLastName", party.getLastName());
                putIfSet(out, "soleTraderTradingAs", party.getTradingAs());
                putIfSet(out, "soleTraderDateOfBirth", party.getDateOfBirth());
            }
            case COMPANY -> out.put("companyName", party.getOrganisationName());
            case ORGANISATION -> out.put("organisationName", party.getOrganisationName());
            default -> throw new IllegalStateException("Unknown party type " + party.getPartyType());
        }
        out.put("partyName", party.displayName());
        putIfSet(out, "partyEmail", party.getEmail());
        putIfSet(out, "partyPhone", party.getPhone());
        putIfSet(out, "primaryAddress", party.getAddress());
        return out;
    }

    private static Map<String, Object> organisationPolicy(Object existing, AgentEntity rep, String caseRole) {
        Map<String, Object> policy = new LinkedHashMap<>(asMap(existing));
        policy.put("Organisation", Map.of("OrganisationID", rep.getOrganisationId()));
        policy.putIfAbsent("OrgPolicyCaseAssignedRole", caseRole);
        return policy;
    }

    private static Optional<AgentEntity> representative(CaseParticipation c, ClaimPartyEntity position,
                                                        LocalDateTime now) {
        return c.representativesOf(position.getPartyId(), position.getClaimId(), now).stream().findFirst();
    }

    private static void place(CaseParticipation c, List<ClaimPartyEntity> positions,
                              Map<LegacySlot, ClaimPartyEntity> slots, LegacySlot first, LegacySlot second) {
        List<ClaimPartyEntity> ordered = positions.stream()
            .sorted(java.util.Comparator.comparingInt(position -> slotOrder(c.party(position.getPartyId()), first)))
            .toList();
        slots.put(first, ordered.get(0));
        if (ordered.size() > 1) {
            slots.put(second, ordered.get(1));
        }
    }

    /** A party already given a slot keeps it; otherwise display order decides. */
    private static int slotOrder(PartyEntity party, LegacySlot first) {
        if (party.getLegacySlot() == first) {
            return Integer.MIN_VALUE;
        }
        return party.getDisplayOrder();
    }

    private static void putIfSet(Map<String, Object> out, String key, Object value) {
        if (value != null) {
            out.put(key, value instanceof java.time.LocalDate date ? date.toString() : value);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static String yesNo(boolean value) {
        return value ? "Yes" : "No";
    }
}
