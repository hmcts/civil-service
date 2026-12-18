package uk.gov.hmcts.reform.civil.notification.handlers.breathingspace;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;

@Component
public class BreathingSpaceLiftedClaimantEmailDTOGenerator extends AbstractBreathingSpaceLipClaimantEmailDTOGenerator {

    public BreathingSpaceLiftedClaimantEmailDTOGenerator(BreathingSpaceEmailHelper helper,
                                                         NotificationsProperties notificationsProperties) {
        super(helper, notificationsProperties);
    }

    @Override
    protected String getEmailTemplateId(CaseData caseData) {
        return caseData.isClaimantBilingual()
            ? notificationsProperties.getNotifyLiPApplicantBreathingSpaceLiftedWelsh()
            : notificationsProperties.getNotifyLiPApplicantBreathingSpaceLifted();
    }

    @Override
    protected String getReferenceTemplate() {
        return "breathing-space-lifted-lip-notification-%s";
    }
}
