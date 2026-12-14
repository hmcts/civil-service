package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;

import java.time.LocalDateTime;

/**
 * What the position machines' guards read: the position, its claim and case, the time, and the input to the action.
 *
 * @param particularsServed for SERVE_CLAIM_FORM, whether the particulars are in or served with the claim form
 * @param response          for RESPOND
 * @param decision          for DECIDE
 * @param outcome           for END
 * @param othersConsent     for END by a claimant: every other claimant consents, or the court has given permission
 */
public record PositionContext(
    CaseParticipation participation,
    ClaimEntity claim,
    ClaimPartyEntity position,
    LocalDateTime now,
    boolean particularsServed,
    ResponseType response,
    ClaimantDecision decision,
    Outcome outcome,
    boolean othersConsent
) {

    public static PositionContext of(CaseParticipation participation, ClaimPartyEntity position, LocalDateTime now) {
        return new PositionContext(participation, participation.claim(position.getClaimId()), position, now,
            false, null, null, null, false);
    }

    public PositionContext withParticularsServed(boolean served) {
        return new PositionContext(participation, claim, position, now, served, response, decision, outcome,
            othersConsent);
    }

    public PositionContext withResponse(ResponseType type) {
        return new PositionContext(participation, claim, position, now, particularsServed, type, decision, outcome,
            othersConsent);
    }

    public PositionContext withDecision(ClaimantDecision value) {
        return new PositionContext(participation, claim, position, now, particularsServed, response, value, outcome,
            othersConsent);
    }

    public PositionContext withOutcome(Outcome value, boolean consent) {
        return new PositionContext(participation, claim, position, now, particularsServed, response, decision, value,
            consent);
    }

    public boolean specified() {
        return claim.getCategory() == ClaimCategory.SPECIFIED;
    }

    public boolean deadlinePassed() {
        return position.getDeadline() != null && now.isAfter(position.getDeadline());
    }
}
