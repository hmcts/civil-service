package uk.gov.hmcts.reform.civil.multiparty.web;

import org.springframework.web.util.HtmlUtils;
import uk.gov.hmcts.reform.civil.multiparty.state.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

/**
 * Small helpers for the PoC screens, which render GOV.UK Design System markup without a template engine.
 */
final class Html {

    /** GOV.UK Frontend's stylesheet, from a pinned CDN build. */
    static final String GOVUK_CSS =
        "https://cdn.jsdelivr.net/npm/govuk-frontend@5.7.1/dist/govuk/govuk-frontend.min.css";

    private Html() {
    }

    static String esc(Object value) {
        return value == null ? "" : HtmlUtils.htmlEscape(value.toString());
    }

    static String page(String title, String serviceName, String body) {
        return """
            <!DOCTYPE html>
            <html lang="en" class="govuk-template govuk-template--rebranded">
            <head>
              <meta charset="utf-8">
              <title>%s - %s</title>
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <link rel="stylesheet" href="%s">
            </head>
            <body class="govuk-template__body govuk-frontend-supported">
              <header class="govuk-header" data-module="govuk-header">
                <div class="govuk-header__container govuk-width-container">
                  <div class="govuk-header__content">
                    <span class="govuk-header__service-name">%s</span>
                  </div>
                </div>
              </header>
              <div class="govuk-width-container">
                <div class="govuk-phase-banner">
                  <p class="govuk-phase-banner__content">
                    <strong class="govuk-tag govuk-phase-banner__content__tag">PoC</strong>
                    <span class="govuk-phase-banner__text">Multiparty proof of concept (CFTD-109). Not a live service.</span>
                  </p>
                </div>
                <main class="govuk-main-wrapper" id="main-content">
                %s
                </main>
              </div>
            </body>
            </html>
            """.formatted(esc(title), esc(serviceName), GOVUK_CSS, esc(serviceName), body);
    }

    /** A coloured tag for a party's step. */
    static String tag(PositionState state) {
        String colour = switch (state) {
            case NOT_SERVED, AWAITING_PARTICULARS -> "grey";
            case AWAITING_RESPONSE -> "yellow";
            case AWAITING_CLAIMANT_DECISION -> "blue";
            case PROCEEDING, ACTIVE -> "green";
            case ENDED -> "red";
        };
        return "<strong class=\"govuk-tag govuk-tag--" + colour + "\">" + esc(label(state)) + "</strong>";
    }

    static String tag(ClaimState state) {
        String colour = switch (state) {
            case PENDING_ISSUE -> "grey";
            case ISSUED -> "blue";
            case IN_MEDIATION -> "purple";
            case CASE_MANAGEMENT -> "green";
            case ENDED -> "red";
        };
        return "<strong class=\"govuk-tag govuk-tag--" + colour + "\">" + esc(label(state)) + "</strong>";
    }

    static String label(PositionState state) {
        return switch (state) {
            case NOT_SERVED -> "Not served";
            case AWAITING_PARTICULARS -> "Awaiting particulars";
            case AWAITING_RESPONSE -> "Response due";
            case AWAITING_CLAIMANT_DECISION -> "Claimant to decide";
            case PROCEEDING -> "Proceeding";
            case ACTIVE -> "Pursuing";
            case ENDED -> "Ended";
        };
    }

    static String label(ClaimState state) {
        return switch (state) {
            case PENDING_ISSUE -> "Pending issue";
            case ISSUED -> "Statements of case";
            case IN_MEDIATION -> "In mediation";
            case CASE_MANAGEMENT -> "Case management";
            case ENDED -> "Ended";
        };
    }

    static String humanise(Enum<?> value) {
        if (value == null) {
            return "";
        }
        String text = value.name().toLowerCase().replace('_', ' ');
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
