package uk.gov.hmcts.reform.dashboard.exceptions;

public class DraftDefendantResponseAlreadyExistsException extends RuntimeException {

    public DraftDefendantResponseAlreadyExistsException() {
        super("A draft defendant response already exists for this case");
    }

    public DraftDefendantResponseAlreadyExistsException(Throwable cause) {
        super("A draft defendant response already exists for this case", cause);
    }
}
