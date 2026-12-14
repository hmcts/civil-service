package uk.gov.hmcts.reform.civil.multiparty.access;

/**
 * The user may not take this action for the parties named.
 */
public class AccessRefused extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AccessRefused(String message) {
        super(message);
    }
}
