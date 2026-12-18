package uk.gov.hmcts.reform.civil.notification.handlers.breathingspace;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;

@Component
public class BreathingSpaceEnterDefendantEmailDTOGenerator extends AbstractBreathingSpaceLipDefendantEmailDTOGenerator {

    public BreathingSpaceEnterDefendantEmailDTOGenerator(BreathingSpaceEmailHelper helper,
                                                         NotificationsProperties notificationsProperties) {
        super(helper, notificationsProperties);
    }

    @Override
    protected String getEmailTemplateId(CaseData caseData) {
        return caseData.isRespondentResponseBilingual()
            ? notificationsProperties.getNotifyEnteredBreathingSpaceForDefendantLipWelsh()
            : notificationsProperties.getNotifyEnteredBreathingSpaceForDefendantLip();
    }

    @Override
    protected String getReferenceTemplate() {
        return "breathing-space-enter-lip-notification-%s";
    }
}
