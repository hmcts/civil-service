package uk.gov.hmcts.reform.civil.multiparty.view;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A case as one user may see it: only their claims, and only the detail they are entitled to. Screens are built from
 * this and nothing else, so nothing a user should not see reaches the browser.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MultipartyView(
    long caseReference,
    String caseState,
    List<String> actingFor,
    List<ClaimView> claims
) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ClaimView(
        UUID id,
        int sequence,
        String kind,
        String category,
        Integer originSequence,
        String summary,
        BigDecimal amount,
        String state,
        String hold,
        List<String> yourCapacities,
        int claimantCount,
        int defendantCount,
        List<PartyView> claimants,
        List<PartyView> defendants,
        List<LineView> lines
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PartyView(UUID id, String name, boolean yours, List<String> representedBy,
                            Map<String, Object> details) {
    }

    /**
     * One defendant's position on a claim, as much of it as the user may see.
     *
     * @param claimantCount how many claimants the line is for; their names are listed up to a limit
     * @param detail whether the user sees the line in full; when false the response and amounts are withheld
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LineView(
        UUID id,
        PartyView defendant,
        int claimantCount,
        List<PartyView> claimants,
        String state,
        String hold,
        boolean detail,
        String responseType,
        BigDecimal amountAdmitted,
        LocalDateTime deadline,
        String outcome,
        Boolean liabilityDecided,
        String waitingFor,
        List<ActionView> actions
    ) {
    }

    public record ActionView(String action, String actor, boolean canSplitByClaimant) {
    }
}
