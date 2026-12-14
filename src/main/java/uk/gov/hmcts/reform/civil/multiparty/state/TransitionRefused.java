package uk.gov.hmcts.reform.civil.multiparty.state;

/**
 * A trigger that the current state, a guard, or a cross-cutting machine does not allow.
 */
public class TransitionRefused extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public TransitionRefused(String message) {
        super(message);
    }
}
