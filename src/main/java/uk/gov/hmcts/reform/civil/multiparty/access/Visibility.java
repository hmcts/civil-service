package uk.gov.hmcts.reform.civil.multiparty.access;

/**
 * How much of something a user may see. SUMMARY is what any party to a claim knows about the others on it: who they
 * are and what step they are at. FULL adds what passes only between the parties to a line, such as the amount
 * admitted, and a party's contact details.
 */
public enum Visibility {
    NONE, SUMMARY, FULL;

    public boolean atLeast(Visibility other) {
        return compareTo(other) >= 0;
    }
}
