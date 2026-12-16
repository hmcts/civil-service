package uk.gov.hmcts.reform.civil.multiparty.state;

import lombok.Builder;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimState;
import uk.gov.hmcts.reform.civil.multiparty.entity.Hold;
import uk.gov.hmcts.reform.civil.multiparty.entity.LineState;

import java.util.List;

/**
 * The facts a rule may look at when deciding whether a claim can move as a whole.
 *
 * @param lines where each of the claim's lines is, and whether its defendant's time to respond has run out
 * @param mediationApplies whether the claim goes to mediation before a judge gives directions
 */
@Builder(toBuilder = true)
public record ClaimContext(
    ClaimState state,
    Hold hold,
    List<LineSnapshot> lines,
    boolean feePaid,
    boolean mediationApplies,
    boolean hearingFeeOverdue
) {

    public record LineSnapshot(LineState state, boolean responseOverdue) {

        boolean open() {
            return state != LineState.ENDED;
        }
    }

    public boolean noOpenLines() {
        return lines.stream().noneMatch(LineSnapshot::open);
    }

    public boolean anyOpenLine() {
        return lines.stream().anyMatch(LineSnapshot::open);
    }

    /**
     * Pleadings are over when at least one line is contested and every other open line is either contested too or
     * out of time to respond: all defendants have defended, or the last defence period has ended.
     */
    public boolean pleadingsComplete() {
        boolean anyContested = lines.stream().anyMatch(l -> l.state() == LineState.IN_CASE_MANAGEMENT);
        boolean othersDone = lines.stream().filter(LineSnapshot::open).allMatch(
            l -> l.state() == LineState.IN_CASE_MANAGEMENT
                || l.state() == LineState.AWAITING_RESPONSE && l.responseOverdue());
        return anyContested && othersDone;
    }

    public boolean held() {
        return hold != null && hold != Hold.NONE;
    }
}
