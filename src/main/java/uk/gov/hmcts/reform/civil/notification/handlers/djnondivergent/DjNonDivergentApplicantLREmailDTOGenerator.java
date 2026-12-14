package uk.gov.hmcts.reform.civil.notification.handlers.djnondivergent;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.notification.handlers.AppSolOneEmailDTOGenerator;
import uk.gov.hmcts.reform.civil.notify.NotificationsProperties;
import uk.gov.hmcts.reform.civil.service.OrganisationService;

import java.util.Map;

import static uk.gov.hmcts.reform.civil.utils.NotificationUtils.getDefendantNameBasedOnCaseType;

@Component
public class DjNonDivergentApplicantLREmailDTOGenerator extends AppSolOneEmailDTOGenerator {

    protected static final String REFERENCE_TEMPLATE = "dj-non-divergent-applicant-notification-%s";

    private final NotificationsProperties notificationsProperties;

    public DjNonDivergentApplicantLREmailDTOGenerator(NotificationsProperties notificationsProperties,
                                                      OrganisationService organisationService) {
        super(organisationService);
        this.notificationsProperties = notificationsProperties;
    }

    /**
     * The template says a default judgment has been made. While the judgment buffer holds the request
     * ({@code JUDGMENT_REQUESTED}) that is not yet true and may never be: a defence, discontinuance or the case going
     * offline cancels it. So the solicitor is emailed only when the judgment is released, not when it is requested.
     */
    @Override
    public Boolean getShouldNotify(CaseData caseData) {
        if (CaseState.JUDGMENT_REQUESTED.equals(caseData.getCcdState())) {
            return Boolean.FALSE;
        }
        return super.getShouldNotify(caseData);
    }

    @Override
    protected String getEmailTemplateId(CaseData caseData) {
        return notificationsProperties.getNotifyDJNonDivergentSpecClaimantTemplate();
    }

    @Override
    protected String getReferenceTemplate() {
        return REFERENCE_TEMPLATE;
    }

    @Override
    protected Map<String, String> addCustomProperties(Map<String, String> properties, CaseData caseData) {
        super.addCustomProperties(properties, caseData);
        properties.put(DEFENDANT_NAME_INTERIM, getDefendantNameBasedOnCaseType(caseData));
        return properties;
    }

}
