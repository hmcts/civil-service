package uk.gov.hmcts.reform.civil.notification.handlers.breathingspace;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;

@Component
public class BreathingSpaceEnterClaimantEmailDTOGenerator extends AbstractBreathingSpaceLipClaimantEmailDTOGenerator {

    public BreathingSpaceEnterClaimantEmailDTOGenerator(BreathingSpaceEmailHelper helper,
                                                        NotificationsProperties notificationsProperties) {
        super(helper, notificationsProperties);
    }

    @Override
    protected String getEmailTemplateId(CaseData caseData) {
        return caseData.isClaimantBilingual()
            ? notificationsProperties.getNotifyApplicant1EnteredBreathingSpaceLipWelsh()
            : notificationsProperties.getNotifyApplicant1EnteredBreathingSpaceLip();
    }

    @Override
    protected String getReferenceTemplate() {
        return "breathing-space-enter-lip-notification-%s";
    }
}
