package uk.gov.hmcts.reform.civil.multiparty.web;

import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.state.DefendantMachine;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionContext;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;
import java.util.UUID;

import static uk.gov.hmcts.reform.civil.multiparty.web.Html.esc;

/**
 * The citizen slice (CFTD-113). Every page is driven by the citizen's own position on the claim: the same code shows a
 * defendant who has not responded, one who has, and one whose co-defendant has answered differently, because only the
 * citizen's own state decides what they see and can do.
 */
final class CitizenPages {

    static final String SERVICE = "Respond to a money claim";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy");

    private CitizenPages() {
    }

    static String home(CaseParticipation c, CaseAccess access, LocalDateTime now, String banner) {
        StringBuilder body = new StringBuilder();
        if (banner != null) {
            body.append("<div class=\"govuk-panel govuk-panel--confirmation\"><h1 class=\"govuk-panel__title\">")
                .append(esc(banner)).append("</h1></div>");
        }
        for (UUID partyId : access.partiesIAm()) {
            PartyEntity me = c.party(partyId);
            body.append("<span class=\"govuk-caption-l\">").append(esc(me.displayName())).append("</span>");
            for (ClaimPartyEntity position : c.positionsOf(partyId)) {
                body.append(claim(c, access, position, now));
            }
        }
        if (access.partiesIAm().isEmpty()) {
            body.append("<h1 class=\"govuk-heading-l\">You are not linked to this claim</h1>");
        }
        return Html.page("Your claim", SERVICE, body.toString());
    }

    private static String claim(CaseParticipation c, CaseAccess access, ClaimPartyEntity position, LocalDateTime now) {
        ClaimEntity claim = c.claim(position.getClaimId());
        StringBuilder out = new StringBuilder("<h1 class=\"govuk-heading-l\">")
            .append(esc(SolicitorPages.side(c, claim, true))).append(" v you</h1>")
            .append("<p class=\"govuk-body\">Claim number ").append(esc(SolicitorPages.formatReference(
                c.caseReference()))).append("-").append(claim.getClaimNumber()).append("</p>");
        if (claim.getDescription() != null) {
            out.append("<p class=\"govuk-body-l\">").append(esc(claim.getDescription())).append("</p>");
        }
        out.append("<h2 class=\"govuk-heading-m\">Where you are</h2>").append(whereYouAre(c, access, position, now));
        long others = c.positionsOn(claim.getId()).stream()
            .filter(other -> other.isDefendant() && !other.getId().equals(position.getId())).count();
        if (others > 0) {
            out.append("<div class=\"govuk-inset-text\">There ").append(others == 1 ? "is 1 other defendant"
                : "are " + others + " other defendants").append(" on this claim. What they do does not change ")
                .append("what you need to do.</div>");
        }
        return out.toString();
    }

    private static String whereYouAre(CaseParticipation c, CaseAccess access, ClaimPartyEntity position,
                                      LocalDateTime now) {
        Set<DefendantMachine.Trigger> available = DefendantMachine.MACHINE.available(position.getState(),
            PositionContext.of(c, position, now));
        boolean canAct = access.actingFor(position.getClaimId()).contains(position.getPartyId());
        String respondUrl = "/multiparty/citizen/cases/" + c.caseReference() + "/claims/"
            + c.claim(position.getClaimId()).getClaimNumber() + "/respond";
        return switch (position.getState()) {
            case AWAITING_RESPONSE -> "<p class=\"govuk-body\">You need to respond by <strong>"
                + DATE.format(position.getDeadline()) + "</strong>.</p>"
                + (position.getDeadline().isBefore(now)
                    ? "<div class=\"govuk-warning-text\"><span class=\"govuk-warning-text__icon\" aria-hidden=\"true\">"
                    + "!</span><strong class=\"govuk-warning-text__text\">The deadline has passed. The claimant can "
                    + "ask for judgment against you, but you can still respond until they do.</strong></div>" : "")
                + (canAct && available.contains(DefendantMachine.Trigger.RESPOND)
                    ? "<a class=\"govuk-button\" href=\"" + respondUrl + "\">Respond to the claim</a>"
                    : "<p class=\"govuk-body\">Your legal representative will respond for you.</p>");
            case AWAITING_CLAIMANT_DECISION -> "<p class=\"govuk-body\">You responded on "
                + DATE.format(position.getResponded()) + ": <strong>"
                + esc(Html.humanise(position.getResponseType()).toLowerCase()) + "</strong>.</p>"
                + "<p class=\"govuk-body\">The claimant has until " + DATE.format(position.getDeadline())
                + " to decide what to do next. We will tell you what they decide.</p>";
            case PROCEEDING -> "<p class=\"govuk-body\">The claim against you is going ahead. The court will decide "
                + "how it is dealt with and tell you what you need to do.</p>";
            case ENDED -> "<p class=\"govuk-body\">The claim against you has ended: "
                + esc(Html.humanise(position.getOutcome()).toLowerCase()) + ".</p>";
            case NOT_SERVED, AWAITING_PARTICULARS -> "<p class=\"govuk-body\">You do not need to do anything yet. "
                + "We will tell you when you need to respond.</p>";
            case ACTIVE -> "<p class=\"govuk-body\">You are bringing this claim.</p>";
        };
    }

    static String respondForm(CaseParticipation c, ClaimEntity claim, String error) {
        StringBuilder body = new StringBuilder();
        if (error != null) {
            body.append("<div class=\"govuk-error-summary\"><div role=\"alert\"><h2 class=\"govuk-error-summary__title\">")
                .append("There is a problem</h2><div class=\"govuk-error-summary__body\"><p class=\"govuk-body\">")
                .append(esc(error)).append("</p></div></div></div>");
        }
        body.append("<form method=\"post\" novalidate><div class=\"govuk-form-group\"><fieldset class=")
            .append("\"govuk-fieldset\"><legend class=\"govuk-fieldset__legend govuk-fieldset__legend--l\">")
            .append("<h1 class=\"govuk-fieldset__heading\">How do you respond to the claim?</h1></legend>")
            .append("<div class=\"govuk-radios\" data-module=\"govuk-radios\">")
            .append(radio("FULL_DEFENCE", "I do not owe any of it", "You will explain why in your defence."))
            .append(radio("PART_ADMISSION", "I owe some of it", "Tell us how much you think you owe."))
            .append(radio("FULL_ADMISSION", "I owe all of it", "You can ask for time to pay."))
            .append("</div></fieldset></div><div class=\"govuk-form-group\"><label class=\"govuk-label\" for=")
            .append("\"amount\">If you owe some of it, how much? (£)</label><input class=\"govuk-input ")
            .append("govuk-input--width-10\" id=\"amount\" name=\"amount\" inputmode=\"decimal\"></div>")
            .append("<button class=\"govuk-button\" type=\"submit\">Submit response</button></form>");
        return Html.page("How do you respond to the claim?", SERVICE, body.toString());
    }

    private static String radio(String value, String label, String hint) {
        return "<div class=\"govuk-radios__item\"><input class=\"govuk-radios__input\" id=\"r-" + value
            + "\" name=\"response\" type=\"radio\" value=\"" + value + "\" aria-describedby=\"h-" + value + "\">"
            + "<label class=\"govuk-label govuk-radios__label\" for=\"r-" + value + "\">" + esc(label) + "</label>"
            + "<div id=\"h-" + value + "\" class=\"govuk-hint govuk-radios__hint\">" + esc(hint) + "</div></div>";
    }
}
