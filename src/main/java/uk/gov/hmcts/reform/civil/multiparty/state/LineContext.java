package uk.gov.hmcts.reform.civil.multiparty.state;

import lombok.Builder;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineOutcome;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;
import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;

import java.time.LocalDateTime;

/**
 * The facts a rule may look at when deciding whether an action is allowed on a line and where it leads.
 *
 * @param claimantsOnLine how many claimants the line is against its defendant for
 * @param otherClaimantsConsent whether the other claimants on the claim agree, or the court has given permission
 * @param outcomeOnConclusion the outcome the court recorded, for an action that ends the line by decision
 */
@Builder(toBuilder = true)
public record LineContext(
    ClaimCategory category,
    ClaimState claimState,
    LineState state,
    Hold hold,
    ResponseType responseType,
    LineOutcome outcome,
    boolean liabilityDecided,
    LocalDateTime servedAt,
    LocalDateTime responseDeadline,
    LocalDateTime stepDeadline,
    LocalDateTime now,
    int claimantsOnLine,
    int claimantsOnClaim,
    boolean otherClaimantsConsent,
    LineOutcome outcomeOnConclusion
) {

    public boolean specified() {
        return category == ClaimCategory.SPEC;
    }

    public boolean responseOverdue() {
        return responseDeadline != null && now.isAfter(responseDeadline);
    }

    public boolean stepOverdue() {
        return stepDeadline != null && now.isAfter(stepDeadline);
    }

    /** PD 51ZB para 6.7: no response six months after the details of the claim were notified. */
    public boolean unansweredForSixMonths() {
        return servedAt != null && now.isAfter(servedAt.toLocalDate().plusMonths(6).atTime(23, 59, 59));
    }

    public boolean admitted() {
        return responseType == ResponseType.FULL_ADMISSION || responseType == ResponseType.PART_ADMISSION;
    }

    public boolean held() {
        return hold != null && hold != Hold.NONE;
    }
}
