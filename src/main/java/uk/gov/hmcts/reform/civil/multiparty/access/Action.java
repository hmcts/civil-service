package uk.gov.hmcts.reform.civil.multiparty.access;

import uk.gov.hmcts.reform.civil.multiparty.model.Capacity;

/**
 * Something a user does on a claim on behalf of one or more parties. Each action is taken for a party in a given
 * capacity on that claim; the policy checks the user may act for every party named.
 */
public enum Action {
    /** Claimant side: serve the claim form or particulars on a defendant. */
    SERVE(Capacity.CLAIMANT),
    /** Defendant side: acknowledge service. */
    ACKNOWLEDGE(Capacity.DEFENDANT),
    /** Defendant side: tell the court an extension has been agreed. */
    AGREE_EXTENSION(Capacity.DEFENDANT),
    /** Defendant side: file a defence or admission. */
    RESPOND(Capacity.DEFENDANT),
    /** Defendant side: bring a counterclaim or additional claim. */
    BRING_PART20_CLAIM(Capacity.DEFENDANT),
    /** Claimant side: ask for default judgment against a defendant. */
    REQUEST_DEFAULT_JUDGMENT(Capacity.CLAIMANT),
    /** Claimant side: decide on a defendant's response. */
    DECIDE(Capacity.CLAIMANT),
    /** Claimant side: stop pursuing the claim, or discontinue it. */
    LEAVE_CLAIM(Capacity.CLAIMANT);

    private final Capacity actsAs;

    Action(Capacity actsAs) {
        this.actsAs = actsAs;
    }

    /** The capacity the parties named in the action must have on the claim. */
    public Capacity actsAs() {
        return actsAs;
    }
}
