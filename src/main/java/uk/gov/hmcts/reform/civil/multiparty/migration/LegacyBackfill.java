package uk.gov.hmcts.reform.civil.multiparty.migration;

import java.util.Set;
import uk.gov.hmcts.reform.civil.multiparty.entity.Capacity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimLineEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.PartyKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraph;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCase;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a case held on the numbered model into parties, claims and lines. It reads the stored case data as a map, as
 * the decentralised runtime holds it, and changes nothing in it: the numbered fields stay in the blob until every
 * reader has moved, and are rebuilt from the tables on read in the meantime.
 *
 * <p>Every case on the numbered model is one original claim with one or two claimants and one or two defendants, so
 * every such case converts. What cannot be recovered exactly is listed in {@link Result#notes()}.
 */
public final class LegacyBackfill {

    /**
     * A converted case.
     *
     * @param notes anything in the case the conversion had to approximate, for the migration report
     */
    public record Result(CaseGraph graph, List<String> notes) {
    }

    private static final List<String> CONTESTED_STATES = List.of(
        "JUDICIAL_REFERRAL", "CASE_PROGRESSION", "HEARING_READINESS", "PREPARE_FOR_HEARING_CONDUCT_HEARING",
        "DECISION_OUTCOME", "IN_MEDIATION");

    private LegacyBackfill() {
    }

    public static Result convert(long caseReference, String ccdState, Map<String, Object> data) {
        List<String> notes = new ArrayList<>();
        SeedCase build = new SeedCase(caseReference);
        CaseGraph graph = build.graph();

        List<UUID> claimants = new ArrayList<>();
        List<UUID> defendants = new ArrayList<>();
        for (LegacySlot slot : LegacySlot.values()) {
            Map<String, Object> details = map(data.get(field(slot)));
            if (details == null) {
                continue;
            }
            UUID id = party(graph, slot, details);
            (slot == LegacySlot.APPLICANT1 || slot == LegacySlot.APPLICANT2 ? claimants : defendants).add(id);
        }
        if (claimants.isEmpty() || defendants.isEmpty()) {
            notes.add("No claimant or no defendant in the case data; nothing converted");
            return new Result(graph, notes);
        }

        ClaimCategory category = "SPEC_CLAIM".equals(data.get("CaseAccessCategory"))
            ? ClaimCategory.SPEC : ClaimCategory.UNSPEC;
        ClaimEntity claim = build.ledger().addClaim(
            ClaimKind.ORIGINAL, category, null, text(data.get("detailsOfClaim")), amount(data), claimants,
            defendants);
        LocalDate issued = date(data.get("issueDate"));
        claim.setIssuedOn(issued);
        claim.setState(claimState(ccdState, issued));
        if ("PROCEEDS_IN_HERITAGE_SYSTEM".equals(ccdState)) {
            claim.setHold(Hold.OFFLINE);
        } else if ("CASE_STAYED".equals(ccdState)) {
            claim.setHold(Hold.STAYED);
            notes.add("Stayed: the step the case was at before the stay is taken from the response data");
        }

        for (ClaimLineEntity line : graph.lines(claim.getId())) {
            String prefix = field(graph.party(graph.defendantPartyId(line)).orElseThrow().getLegacySlot());
            line(line, prefix, category, ccdState, issued, data, notes);
        }
        if (separateClaimantsAnsweredDifferently(graph, data)) {
            boolean spec = category == ClaimCategory.SPEC;
            List<String> answers = new ArrayList<>();
            for (ClaimLineEntity line : graph.lines(claim.getId())) {
                String answer = text(data.get(LegacyProjection.responseTypeField(graph, line, spec)));
                line.setResponseType(responseType(answer));
                answers.add(answer);
            }
            notes.add("The defendant answered the two claimants differently (" + String.join(", ", answers)
                          + "): each claimant has a line of their own");
        }
        representatives(build, data, claimants, defendants, issued);
        return new Result(graph, notes);
    }

    private static void line(ClaimLineEntity line, String prefix, ClaimCategory category, String ccdState,
                             LocalDate issued, Map<String, Object> data, List<String> notes) {
        LocalDateTime served = category == ClaimCategory.SPEC
            ? (issued == null ? null : issued.atStartOfDay())
            : dateTime(data.get("claimDetailsNotificationDate"));
        line.setServedAt(served);
        line.setAcknowledgedAt(dateTime(data.get(prefix + "AcknowledgeNotificationDate")));
        line.setResponseDeadline(dateTime(data.get(prefix + "ResponseDeadline")));
        line.setRespondedAt(dateTime(data.get(prefix + "ResponseDate")));
        String response = text(data.get(prefix + (category == ClaimCategory.SPEC
            ? "ClaimResponseTypeForSpec" : "ClaimResponseType")));
        if ("COUNTER_CLAIM".equals(response)) {
            line.setResponseType(ResponseType.FULL_DEFENCE);
            notes.add(prefix + " responded with a counterclaim, which has no data online: recorded as a defence; "
                          + "the counterclaim itself has to be added as a claim by hand");
        } else if (response != null) {
            line.setResponseType(ResponseType.valueOf(response));
        }

        if (List.of("CASE_DISMISSED", "CASE_SETTLED", "CASE_DISCONTINUED", "CLOSED", "All_FINAL_ORDERS_ISSUED")
            .contains(ccdState)) {
            line.setState(LineState.ENDED);
            line.setOutcome(switch (ccdState) {
                case "CASE_DISMISSED" -> LineOutcome.DISMISSED;
                case "CASE_SETTLED" -> LineOutcome.SETTLED;
                case "CASE_DISCONTINUED" -> LineOutcome.DISCONTINUED;
                case "All_FINAL_ORDERS_ISSUED" -> LineOutcome.JUDGMENT_AFTER_HEARING;
                default -> LineOutcome.NOT_PROCEEDED;
            });
            if ("All_FINAL_ORDERS_ISSUED".equals(ccdState) || "CLOSED".equals(ccdState)) {
                notes.add(prefix + ": the kind of ending is not held per defendant; taken from the case state");
            }
        } else if (CONTESTED_STATES.contains(ccdState)) {
            line.setState(LineState.IN_CASE_MANAGEMENT);
        } else if (line.getRespondedAt() != null) {
            line.setState(LineState.AWAITING_CLAIMANT);
            line.setStepDeadline(dateTime(data.get("applicant1ResponseDeadline")));
        } else if (served != null) {
            line.setState(LineState.AWAITING_RESPONSE);
        } else {
            line.setState(LineState.AWAITING_SERVICE);
            line.setStepDeadline(dateTime(data.get("claimNotificationDeadline")));
        }
    }

    /**
     * A defendant who answered two claimants differently was already treating them apart, which the numbered model
     * records in pair-level fields. Each claimant gets a line of their own, and the claim is marked as not jointly
     * held, since the two were dealt with apart. The answers themselves are left to the caller: the conversion takes
     * them from the same data, and the existing-event hook takes them as the response it is replaying.
     *
     * @return whether the line was split
     */
    public static boolean separateClaimantsAnsweredDifferently(CaseGraph graph, Map<String, Object> data) {
        ClaimEntity claim = graph.claimsInOrder().stream()
            .filter(c -> c.getKind() == ClaimKind.ORIGINAL).findFirst().orElse(null);
        if (claim == null) {
            return false;
        }
        List<ClaimLineEntity> lines = graph.lines(claim.getId());
        List<UUID> claimants = graph.claimParties(claim.getId(), Capacity.CLAIMANT).stream()
            .map(ClaimPartyEntity::getPartyId).toList();
        if (claimants.size() != 2 || lines.size() != 1) {
            return false;
        }
        boolean spec = claim.getCategory() == ClaimCategory.SPEC;
        String toFirst = text(data.get(spec ? "claimant1ClaimResponseTypeForSpec" : "respondent1ClaimResponseType"));
        String toSecond = text(data.get(spec
            ? "claimant2ClaimResponseTypeForSpec" : "respondent1ClaimResponseTypeToApplicant2"));
        boolean differs = toFirst != null && toSecond != null && !toFirst.equals(toSecond)
            && (!spec || "No".equals(data.get("defendantSingleResponseToBothClaimants")));
        if (!differs) {
            return false;
        }
        claim.setJointlyHeld(false);
        new CaseLedger(graph).separate(lines.getFirst().getId(), Set.of(claimants.get(1)));
        return true;
    }

    /** The response a numbered field holds, as a line records it; a counterclaim is a defence with a new claim. */
    public static ResponseType responseType(String response) {
        if (response == null) {
            return null;
        }
        return "COUNTER_CLAIM".equals(response) ? ResponseType.FULL_DEFENCE : ResponseType.valueOf(response);
    }

    /** The organisation acting for the party in a numbered slot, as the organisation policies have it. */
    public static String organisationFor(Map<String, Object> data, LegacySlot slot) {
        return switch (slot) {
            case APPLICANT1, APPLICANT2 -> organisation(data, "applicant1OrganisationPolicy");
            case RESPONDENT1 -> organisation(data, "respondent1OrganisationPolicy");
            case RESPONDENT2 -> "Yes".equals(data.get("respondent2SameLegalRepresentative"))
                ? organisation(data, "respondent1OrganisationPolicy")
                : organisation(data, "respondent2OrganisationPolicy");
        };
    }

    private static ClaimState claimState(String ccdState, LocalDate issued) {
        return switch (ccdState == null ? "" : ccdState) {
            case "PENDING_CASE_ISSUED" -> ClaimState.PENDING_ISSUE;
            case "IN_MEDIATION" -> ClaimState.MEDIATION;
            case "JUDICIAL_REFERRAL", "CASE_PROGRESSION" -> ClaimState.DIRECTIONS;
            case "HEARING_READINESS", "PREPARE_FOR_HEARING_CONDUCT_HEARING" -> ClaimState.LISTED;
            case "DECISION_OUTCOME" -> ClaimState.DECISION;
            case "CASE_DISMISSED", "CASE_SETTLED", "CASE_DISCONTINUED", "CLOSED", "All_FINAL_ORDERS_ISSUED" ->
                ClaimState.CLOSED;
            default -> issued == null ? ClaimState.PENDING_ISSUE : ClaimState.PLEADINGS;
        };
    }

    /** Each represented party gets an engagement naming the organisation in its slot's organisation policy. */
    private static void representatives(SeedCase build, Map<String, Object> data, List<UUID> claimants,
                                        List<UUID> defendants, LocalDate issued) {
        String claimantFirm = organisation(data, "applicant1OrganisationPolicy");
        claimants.forEach(id -> engage(build, claimantFirm, id, issued));
        String firstFirm = organisation(data, "respondent1OrganisationPolicy");
        String secondFirm = "Yes".equals(data.get("respondent2SameLegalRepresentative"))
            ? firstFirm : organisation(data, "respondent2OrganisationPolicy");
        engage(build, firstFirm, defendants.get(0), issued);
        if (defendants.size() > 1) {
            engage(build, secondFirm, defendants.get(1), issued);
        }
    }

    private static void engage(SeedCase build, String organisationId, UUID partyId, LocalDate from) {
        if (organisationId != null) {
            build.engage(EngagementKind.REPRESENTATIVE, null, organisationId, null, partyId, null, from, null);
        }
    }

    private static UUID party(CaseGraph graph, LegacySlot slot, Map<String, Object> details) {
        String type = text(details.get("type"));
        PartyEntity party = PartyEntity.builder()
            .id(UUID.randomUUID())
            .caseReference(graph.caseReference())
            .kind(type == null ? PartyKind.INDIVIDUAL : PartyKind.valueOf(type))
            .name(name(details))
            .legacySlot(slot)
            .details(details)
            .build();
        graph.parties().add(party);
        return party.getId();
    }

    public static String name(Map<String, Object> details) {
        for (String key : List.of("partyName", "companyName", "organisationName")) {
            if (details.get(key) != null) {
                return details.get(key).toString();
            }
        }
        for (String prefix : List.of("individual", "soleTrader")) {
            if (details.get(prefix + "LastName") != null) {
                return (text(details.get(prefix + "FirstName")) + " " + details.get(prefix + "LastName")).trim();
            }
        }
        return "Unnamed party";
    }

    private static String organisation(Map<String, Object> data, String policyField) {
        Map<String, Object> policy = map(data.get(policyField));
        Map<String, Object> organisation = policy == null ? null : map(policy.get("Organisation"));
        return organisation == null ? null : text(organisation.get("OrganisationID"));
    }

    private static BigDecimal amount(Map<String, Object> data) {
        Object total = data.get("totalClaimAmount");
        return total == null ? null : new BigDecimal(total.toString());
    }

    /** The prefix of the numbered fields that hold a party, such as respondent2. */
    public static String field(LegacySlot slot) {
        return switch (slot) {
            case APPLICANT1 -> "applicant1";
            case APPLICANT2 -> "applicant2";
            case RESPONDENT1 -> "respondent1";
            case RESPONDENT2 -> "respondent2";
        };
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> ? (Map<String, Object>) value : null;
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static LocalDate date(Object value) {
        return value == null ? null : LocalDate.parse(value.toString().substring(0, 10));
    }

    private static LocalDateTime dateTime(Object value) {
        return value == null ? null : LocalDateTime.parse(value.toString());
    }
}
