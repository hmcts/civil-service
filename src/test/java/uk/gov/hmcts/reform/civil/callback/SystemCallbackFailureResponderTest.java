package uk.gov.hmcts.reform.civil.callback;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.reform.ccd.client.model.AboutToStartOrSubmitCallbackResponse;
import uk.gov.hmcts.reform.ccd.client.model.CallbackResponse;

import static org.assertj.core.api.Assertions.assertThat;

class SystemCallbackFailureResponderTest {

    private static final String SYSTEM_ROLES = "caseworker,caseworker-civil,caseworker-civil-systemupdate";

    private final SystemCallbackFailureResponder responder = new SystemCallbackFailureResponder(true);

    @Test
    void appliesToBlockingCallbacksForTheSystemUpdateUser() {
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, SYSTEM_ROLES)).isTrue();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_START, SYSTEM_ROLES)).isTrue();
        assertThat(responder.appliesTo(CallbackType.MID, SYSTEM_ROLES)).isTrue();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, " caseworker , caseworker-civil-systemupdate ")).isTrue();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, "caseworker, caseworker-civil-systemupdate")).isTrue();
    }

    @Test
    void doesNotApplyToRealUsers() {
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, "caseworker,caseworker-civil,caseworker-civil-admin")).isFalse();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, "citizen")).isFalse();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, null)).isFalse();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, "")).isFalse();
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, " ")).isFalse();
        // a similarly named role must not match
        assertThat(responder.appliesTo(CallbackType.ABOUT_TO_SUBMIT, "caseworker-civil-systemupdate-readonly")).isFalse();
    }

    @Test
    void doesNotApplyToSubmittedCallbacks() {
        assertThat(responder.appliesTo(CallbackType.SUBMITTED, SYSTEM_ROLES)).isFalse();
    }

    @Test
    void doesNotApplyWhenSwitchedOff() {
        assertThat(new SystemCallbackFailureResponder(false).appliesTo(CallbackType.ABOUT_TO_SUBMIT, SYSTEM_ROLES)).isFalse();
    }

    @Test
    void returnsTheLabelledExceptionAsTheOnlyCallbackError() {
        CallbackResponse response = responder.toCallbackError(
            new NullPointerException("repayment plan is null"), 1792450652432573L,
            "GEN_JUDGMENT_BY_ADMISSION_DOC_CLAIMANT", CallbackType.ABOUT_TO_SUBMIT);

        assertThat(response).isInstanceOf(AboutToStartOrSubmitCallbackResponse.class);
        AboutToStartOrSubmitCallbackResponse body = (AboutToStartOrSubmitCallbackResponse) response;
        assertThat(body.getErrors())
            .containsExactly("NOT RETRYABLE: java.lang.NullPointerException: repayment plan is null");
        assertThat(body.getData()).isNull();
    }

    @Test
    void logsTheOriginalExceptionAtErrorLevelWithItsStackTrace() {
        Logger logger = (Logger) LoggerFactory.getLogger(SystemCallbackFailureResponder.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            NullPointerException original = new NullPointerException("repayment plan is null");

            responder.toCallbackError(original, 1792450652432573L,
                                      "GEN_JUDGMENT_BY_ADMISSION_DOC_CLAIMANT", CallbackType.ABOUT_TO_SUBMIT);

            assertThat(appender.list).hasSize(1);
            ILoggingEvent event = appender.list.get(0);
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage())
                .contains("1792450652432573", "GEN_JUDGMENT_BY_ADMISSION_DOC_CLAIMANT",
                          "NOT RETRYABLE: java.lang.NullPointerException: repayment plan is null");
            assertThat(event.getThrowableProxy()).isNotNull();
            assertThat(event.getThrowableProxy().getClassName()).isEqualTo("java.lang.NullPointerException");
            assertThat(event.getThrowableProxy().getStackTraceElementProxyArray()).isNotEmpty();
        } finally {
            logger.detachAppender(appender);
        }
    }
}
