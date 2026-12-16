package uk.gov.hmcts.reform.civil.multiparty.service;

public class ActionNotAllowedException extends RuntimeException {

    public ActionNotAllowedException(String message) {
        super(message);
    }
}
