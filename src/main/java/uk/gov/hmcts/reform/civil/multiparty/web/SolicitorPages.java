package uk.gov.hmcts.reform.civil.multiparty.web;

import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.access.Detail;
import uk.gov.hmcts.reform.civil.multiparty.model.AgentEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.state.DefendantMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionContext;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static uk.gov.hmcts.reform.civil.multiparty.web.Html.esc;

/**
 * The legal representative's screens. Everything shown goes through the access policy's answer; nothing here decides
 * what the user may see or do.
 */
final class SolicitorPages {

    static final String SERVICE = "Civil money claims: multiparty";
    static final int PAGE_SIZE = 15;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy");

    private SolicitorPages() {
    }

    /** What the parties table shows: everyone, or only the user's own clients, and which page. */
    record Filter(boolean mineOnly, PositionState state, int page) {
    }

    static String overview(CaseParticipation c, CaseAccess access, LocalDateTime now, Filter filter, String banner,
                           String backToCase) {
        StringBuilder body = new StringBuilder();
        if (backToCase != null) {
            body.append("<a class=\"govuk-back-link\" href=\"").append(esc(backToCase))
                .append("\">Back to the case in Manage Case</a>");
        }
        if (banner != null) {
            body.append("""
                <div class="govuk-notification-banner govuk-notification-banner--success" role="alert">
                  <div class="govuk-notification-banner__header">
                    <h2 class="govuk-notification-banner__title">Success</h2></div>
                  <div class="govuk-notification-banner__content"><p class="govuk-notification-banner__heading">%s</p>
                  </div></div>""".formatted(esc(banner)));
        }
        body.append("<span class=\"govuk-caption-l\">Case ").append(esc(formatReference(c.caseReference())))
            .append("</span><h1 class=\"govuk-heading-l\">").append(esc(title(c))).append("</h1>");
        body.append(actingFor(c, access));
        body.append(claimMap(c, access));
        for (ClaimEntity claim : c.claims()) {
            Detail detail = access.claimDetail(claim.getId());
            if (detail != Detail.NONE) {
                body.append(claimSection(c, access, claim, detail, now, filter));
            }
        }
        return Html.page(title(c), SERVICE, body.toString());
    }

    private static String actingFor(CaseParticipation c, CaseAccess access) {
        List<String> names = access.partiesActedFor().stream().map(id -> c.party(id).displayName()).sorted()
            .toList();
        if (access.internal()) {
            return "<p class=\"govuk-body\">You can see the whole case.</p>";
        }
        String shown = names.size() <= 6 ? String.join(", ", names)
            : String.join(", ", names.subList(0, 5)) + " and " + (names.size() - 5) + " others";
        return "<div class=\"govuk-inset-text\">You act for <strong>" + names.size() + "</strong> "
            + (names.size() == 1 ? "party" : "parties") + ": " + esc(shown) + "</div>";
    }

    /** How the claims relate: which claim each Part 20 claim was brought in. */
    private static String claimMap(CaseParticipation c, CaseAccess access) {
        if (c.claims().size() < 2) {
            return "";
        }
        StringBuilder out = new StringBuilder("<h2 class=\"govuk-heading-m\">Claims on this case</h2>"
            + "<dl class=\"govuk-summary-list\">");
        for (ClaimEntity claim : c.claims()) {
            if (access.claimDetail(claim.getId()) == Detail.NONE) {
                continue;
            }
            out.append("<div class=\"govuk-summary-list__row\"><dt class=\"govuk-summary-list__key\">")
                .append("<a class=\"govuk-link\" href=\"#claim-").append(claim.getClaimNumber()).append("\">Claim ")
                .append(claim.getClaimNumber()).append("</a></dt><dd class=\"govuk-summary-list__value\">")
                .append(esc(sides(c, claim)));
            if (claim.getArisesFromClaimId() != null) {
                out.append("<br><span class=\"govuk-hint\">").append(esc(Html.humanise(claim.getKind())))
                    .append(" brought in claim ").append(c.claim(claim.getArisesFromClaimId()).getClaimNumber())
                    .append("</span>");
            }
            out.append("</dd><dd class=\"govuk-summary-list__actions\">").append(Html.tag(claim.getState()))
                .append("</dd></div>");
        }
        return out.append("</dl>").toString();
    }

    private static String claimSection(CaseParticipation c, CaseAccess access, ClaimEntity claim, Detail detail,
                                       LocalDateTime now, Filter filter) {
        StringBuilder out = new StringBuilder();
        out.append("<h2 class=\"govuk-heading-m\" id=\"claim-").append(claim.getClaimNumber()).append("\">Claim ")
            .append(claim.getClaimNumber()).append(": ").append(esc(Html.humanise(claim.getKind()))).append(" ")
            .append(Html.tag(claim.getState()));
        if (claim.isStayed()) {
            out.append(" <strong class=\"govuk-tag govuk-tag--orange\">Stayed</strong>");
        }
        out.append("</h2>");
        if (detail == Detail.FULL && claim.getDescription() != null) {
            out.append("<p class=\"govuk-body\">").append(esc(claim.getDescription())).append(" <span class=")
                .append("\"govuk-hint\">(").append(esc(Html.humanise(claim.getCategory()))).append(")</span></p>");
        }
        if (detail == Detail.OUTLINE) {
            out.append("<p class=\"govuk-body\">You are not a party to this claim, so you can see who is on it ")
                .append("but not their responses.</p>");
        }
        out.append(stepCounts(c, claim, access));
        out.append(actions(c, access, claim, now));
        out.append(partiesTable(c, access, claim, now, filter));
        return out.toString();
    }

    /** How many defendants are at each step: divergence at a glance, however many parties there are. */
    private static String stepCounts(CaseParticipation c, ClaimEntity claim, CaseAccess access) {
        if (access.claimDetail(claim.getId()) != Detail.FULL) {
            return "";
        }
        Map<PositionState, Long> counts = new EnumMap<>(PositionState.class);
        counts.putAll(c.positionsOn(claim.getId()).stream().filter(ClaimPartyEntity::isDefendant)
            .collect(Collectors.groupingBy(ClaimPartyEntity::getState, Collectors.counting())));
        long claimants = c.positionsOn(claim.getId()).stream().filter(ClaimPartyEntity::isClaimant).count();
        StringBuilder out = new StringBuilder("<p class=\"govuk-body\">").append(claimants)
            .append(claimants == 1 ? " claimant, " : " claimants, ")
            .append(counts.values().stream().mapToLong(Long::longValue).sum()).append(" defendants: ");
        out.append(counts.entrySet().stream()
            .map(entry -> Html.tag(entry.getKey()) + " " + entry.getValue())
            .collect(Collectors.joining(" &nbsp; ")));
        return out.append("</p>").toString();
    }

    private static String actions(CaseParticipation c, CaseAccess access, ClaimEntity claim, LocalDateTime now) {
        long toRespond = respondable(c, access, claim, now).size();
        long toDecide = decidable(c, access, claim).size();
        StringBuilder out = new StringBuilder("<div class=\"govuk-button-group\">");
        String base = "/multiparty/cases/" + c.caseReference() + "/claims/" + claim.getClaimNumber();
        if (toRespond > 0) {
            out.append("<a class=\"govuk-button\" href=\"").append(base).append("/respond\">Respond for ")
                .append(toRespond).append(toRespond == 1 ? " client" : " clients").append("</a>");
        }
        if (toDecide > 0) {
            out.append("<a class=\"govuk-button govuk-button--secondary\" href=\"").append(base)
                .append("/decide\">Decide on ").append(toDecide).append(toDecide == 1 ? " response" : " responses")
                .append("</a>");
        }
        return out.append("</div>").toString();
    }

    private static String partiesTable(CaseParticipation c, CaseAccess access, ClaimEntity claim,
                                       LocalDateTime now, Filter filter) {
        List<ClaimPartyEntity> rows = c.positionsOn(claim.getId()).stream()
            .filter(position -> access.partyDetail(claim.getId(), position.getPartyId()) != Detail.NONE)
            .filter(position -> !filter.mineOnly() || access.actingFor(claim.getId()).contains(position.getPartyId()))
            .filter(position -> filter.state() == null || position.getState() == filter.state())
            .sorted(java.util.Comparator.comparing(ClaimPartyEntity::getCapacity)
                .thenComparingInt(position -> c.party(position.getPartyId()).getDisplayOrder()))
            .toList();
        int pages = Math.max(1, (rows.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(Math.max(filter.page(), 1), pages);
        List<ClaimPartyEntity> shown = rows.subList((page - 1) * PAGE_SIZE, Math.min(rows.size(), page * PAGE_SIZE));

        StringBuilder out = new StringBuilder("<table class=\"govuk-table\"><caption class=\"govuk-table__caption ")
            .append("govuk-table__caption--s\">Parties (").append(rows.size()).append(rows.size() > PAGE_SIZE
                ? ", page " + page + " of " + pages : "").append(")</caption><thead class=\"govuk-table__head\">")
            .append("<tr class=\"govuk-table__row\"><th class=\"govuk-table__header\">Party</th>")
            .append("<th class=\"govuk-table__header\">On this claim</th><th class=\"govuk-table__header\">Step</th>")
            .append("<th class=\"govuk-table__header\">Response</th>")
            .append("<th class=\"govuk-table__header\">Representative</th></tr></thead><tbody>");
        for (ClaimPartyEntity position : shown) {
            Detail detail = access.partyDetail(claim.getId(), position.getPartyId());
            PartyEntity party = c.party(position.getPartyId());
            boolean mine = access.actingFor(claim.getId()).contains(party.getId());
            out.append("<tr class=\"govuk-table__row\"><td class=\"govuk-table__cell\">").append(esc(party.displayName()));
            if (mine) {
                out.append(" <strong class=\"govuk-tag govuk-tag--turquoise\">Your client</strong>");
            }
            out.append("</td><td class=\"govuk-table__cell\">").append(esc(Html.humanise(position.getCapacity())))
                .append("</td><td class=\"govuk-table__cell\">")
                .append(detail.atLeast(Detail.SUMMARY) ? Html.tag(position.getState()) : "")
                .append(detail == Detail.FULL && position.getDeadline() != null
                    ? "<br><span class=\"govuk-hint\">by " + DATE.format(position.getDeadline()) + "</span>" : "")
                .append("</td><td class=\"govuk-table__cell\">")
                .append(detail.atLeast(Detail.SUMMARY) ? esc(Html.humanise(position.getResponseType())) : "")
                .append(detail == Detail.FULL && position.getAmountAdmitted() != null
                    ? " (£" + esc(position.getAmountAdmitted().toPlainString()) + ")" : "")
                .append("</td><td class=\"govuk-table__cell\">")
                .append(detail.atLeast(Detail.SUMMARY) ? esc(c.representativesOf(party.getId(), claim.getId(), now)
                    .stream().map(AgentEntity::getName).collect(Collectors.joining(", "))) : "")
                .append("</td></tr>");
        }
        out.append("</tbody></table>");
        if (pages > 1) {
            out.append("<nav class=\"govuk-pagination\" aria-label=\"Pagination\"><ul class=\"govuk-pagination__list\">");
            for (int i = 1; i <= pages; i++) {
                out.append("<li class=\"govuk-pagination__item").append(i == page ? " govuk-pagination__item--current"
                    : "").append("\"><a class=\"govuk-link govuk-pagination__link\" href=\"?page=").append(i)
                    .append(filter.mineOnly() ? "&mine=true" : "").append("#claim-").append(claim.getClaimNumber())
                    .append("\">").append(i).append("</a></li>");
            }
            out.append("</ul></nav>");
        }
        return out.toString();
    }

    /** The defendants the user acts for on this claim who can respond now. */
    static List<ClaimPartyEntity> respondable(CaseParticipation c, CaseAccess access, ClaimEntity claim,
                                              LocalDateTime now) {
        return c.positionsOn(claim.getId()).stream()
            .filter(ClaimPartyEntity::isDefendant)
            .filter(position -> access.actingFor(claim.getId()).contains(position.getPartyId()))
            .filter(position -> DefendantMachine.MACHINE.available(position.getState(),
                PositionContext.of(c, position, now)).contains(DefendantMachine.Trigger.RESPOND))
            .toList();
    }

    /** Defendants awaiting the claimants' decision, where the user acts for the claimants on this claim. */
    static List<ClaimPartyEntity> decidable(CaseParticipation c, CaseAccess access, ClaimEntity claim) {
        boolean actsForClaimants = c.positionsOn(claim.getId()).stream()
            .anyMatch(position -> position.isClaimant() && access.actingFor(claim.getId())
                .contains(position.getPartyId()));
        if (!actsForClaimants) {
            return List.of();
        }
        return c.positionsOn(claim.getId()).stream()
            .filter(position -> position.isDefendant() && position.getState() == PositionState.AWAITING_CLAIMANT_DECISION)
            .toList();
    }

    static String respondForm(CaseParticipation c, CaseAccess access, ClaimEntity claim, LocalDateTime now,
                              String error) {
        StringBuilder body = new StringBuilder();
        errorSummary(body, error);
        body.append("<span class=\"govuk-caption-l\">Claim ").append(claim.getClaimNumber())
            .append("</span><h1 class=\"govuk-heading-l\">Respond for your clients</h1>")
            .append("<p class=\"govuk-body\">Tick each client this submission is for, and choose their response. ")
            .append("Clients can give different responses.</p>")
            .append("<form method=\"post\" novalidate>");
        for (ClaimPartyEntity position : respondable(c, access, claim, now)) {
            PartyEntity party = c.party(position.getPartyId());
            String id = party.getId().toString();
            body.append("<div class=\"govuk-form-group\"><fieldset class=\"govuk-fieldset\"><legend class=")
                .append("\"govuk-fieldset__legend govuk-fieldset__legend--s\">").append(esc(party.displayName()))
                .append(" <span class=\"govuk-hint\">response due ").append(DATE.format(position.getDeadline()))
                .append("</span></legend><div class=\"govuk-checkboxes govuk-checkboxes--small\"><div class=")
                .append("\"govuk-checkboxes__item\"><input class=\"govuk-checkboxes__input\" type=\"checkbox\" ")
                .append("name=\"defendant\" value=\"").append(id).append("\" id=\"d-").append(id).append("\">")
                .append("<label class=\"govuk-label govuk-checkboxes__label\" for=\"d-").append(id)
                .append("\">Include in this submission</label></div></div>")
                .append("<label class=\"govuk-label\" for=\"r-").append(id).append("\">Response</label>")
                .append("<select class=\"govuk-select\" name=\"response-").append(id).append("\" id=\"r-")
                .append(id).append("\">");
            for (ResponseType type : ResponseType.values()) {
                if (type == ResponseType.STATES_PAID && !claim.getCategory().name().equals("SPECIFIED")) {
                    continue;
                }
                body.append("<option value=\"").append(type.name()).append("\">").append(esc(Html.humanise(type)))
                    .append("</option>");
            }
            body.append("</select> <label class=\"govuk-label\" for=\"a-").append(id).append("\">Amount admitted ")
                .append("(part admission only)</label><input class=\"govuk-input govuk-input--width-10\" name=")
                .append("\"amount-").append(id).append("\" id=\"a-").append(id).append("\">")
                .append("</fieldset></div>");
        }
        body.append("<button class=\"govuk-button\" type=\"submit\">File responses</button></form>");
        return Html.page("Respond for your clients", SERVICE, body.toString());
    }

    static String decideForm(CaseParticipation c, CaseAccess access, ClaimEntity claim, LocalDateTime now,
                             String error) {
        StringBuilder body = new StringBuilder();
        errorSummary(body, error);
        body.append("<span class=\"govuk-caption-l\">Claim ").append(claim.getClaimNumber())
            .append("</span><h1 class=\"govuk-heading-l\">Decide on the defendants' responses</h1>")
            .append("<p class=\"govuk-body\">Decide on each defendant separately. The claim carries on against ")
            .append("anyone you proceed against, whatever you decide for the others.</p>")
            .append("<form method=\"post\" novalidate>");
        access.actingFor(claim.getId()).stream()
            .filter(partyId -> c.position(claim.getId(), partyId).map(ClaimPartyEntity::isClaimant).orElse(false))
            .forEach(partyId -> body.append("<input type=\"hidden\" name=\"claimant\" value=\"").append(partyId)
                .append("\">"));
        for (ClaimPartyEntity position : decidable(c, access, claim)) {
            PartyEntity party = c.party(position.getPartyId());
            String id = party.getId().toString();
            body.append("<div class=\"govuk-form-group\"><label class=\"govuk-label govuk-label--s\" for=\"x-")
                .append(id).append("\">").append(esc(party.displayName())).append(": ")
                .append(esc(Html.humanise(position.getResponseType()).toLowerCase()))
                .append(position.getAmountAdmitted() == null ? "" : " of £" + position.getAmountAdmitted())
                .append("</label><select class=\"govuk-select\" name=\"decision-").append(id).append("\" id=\"x-")
                .append(id).append("\"><option value=\"\">Not now</option>");
            for (ClaimantDecision decision : ClaimantDecision.values()) {
                if (allowed(c, position, decision, now)) {
                    body.append("<option value=\"").append(decision.name()).append("\">")
                        .append(esc(Html.humanise(decision))).append("</option>");
                }
            }
            body.append("</select></div>");
        }
        body.append("<button class=\"govuk-button\" type=\"submit\">Save decisions</button></form>");
        return Html.page("Decide on responses", SERVICE, body.toString());
    }

    /** Offer only the decisions the state machine would accept for this response. */
    private static boolean allowed(CaseParticipation c, ClaimPartyEntity position, ClaimantDecision decision,
                                   LocalDateTime now) {
        return DefendantMachine.MACHINE.find(position.getState(), DefendantMachine.Trigger.DECIDE,
            PositionContext.of(c, position, now).withDecision(decision)).isPresent();
    }

    private static void errorSummary(StringBuilder body, String error) {
        if (error != null) {
            body.append("<div class=\"govuk-error-summary\" data-module=\"govuk-error-summary\"><div role=\"alert\">")
                .append("<h2 class=\"govuk-error-summary__title\">There is a problem</h2><div class=")
                .append("\"govuk-error-summary__body\"><p class=\"govuk-body\">").append(esc(error))
                .append("</p></div></div></div>");
        }
    }

    static String title(CaseParticipation c) {
        ClaimEntity main = c.mainClaims().isEmpty() ? c.claims().getFirst() : c.mainClaims().getFirst();
        return sides(c, main);
    }

    /** "Priya Shah v Ashby Design Partnership", or "Passenger 01 and 51 others v Sunward Holidays Ltd". */
    static String sides(CaseParticipation c, ClaimEntity claim) {
        return side(c, claim, true) + " v " + side(c, claim, false);
    }

    static String side(CaseParticipation c, ClaimEntity claim, boolean claimants) {
        List<String> names = c.positionsOn(claim.getId()).stream()
            .filter(position -> claimants == position.isClaimant())
            .map(position -> c.party(position.getPartyId()).displayName())
            .toList();
        if (names.isEmpty()) {
            return "";
        }
        return names.size() <= 2 ? String.join(" and ", names)
            : names.getFirst() + " and " + (names.size() - 1) + " others";
    }

    static String formatReference(long reference) {
        String digits = String.valueOf(reference);
        return digits.length() == 16
            ? digits.substring(0, 4) + "-" + digits.substring(4, 8) + "-" + digits.substring(8, 12) + "-"
            + digits.substring(12) : digits;
    }
}
