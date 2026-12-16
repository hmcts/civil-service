package uk.gov.hmcts.reform.civil.multiparty.access;

public class AccessDeniedOnCaseException extends RuntimeException {

    public AccessDeniedOnCaseException() {
        super("Not found");
    }
}
