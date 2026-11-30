package uk.gov.hmcts.reform.civil.handler.migration;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.bulkupdate.csv.MediationCaseReference;
import uk.gov.hmcts.reform.civil.model.CaseData;
import uk.gov.hmcts.reform.civil.model.Mediation;
import uk.gov.hmcts.reform.civil.model.MediationSuccessful;

import java.time.LocalDate;

@Component
public class UpdateMediationSettlementDateTask extends MigrationTaskWithMetadata<MediationCaseReference> {

    public UpdateMediationSettlementDateTask() {
        super(
            MediationCaseReference.class,
            "UpdateMediationSettlementDateTask",
            "Update mediation settlement date",
            "Updates the mediation settlement date using the supplied case reference."
        );
    }

    @Override
    protected CaseData migrateCaseData(CaseData caseData, MediationCaseReference caseReference) {
        LocalDate settlementDate = caseReference.getMediationSettlementAgreedAt();
        if (settlementDate == null) {
            return caseData;
        }
        Mediation mediation = caseData.getMediation();
        if (mediation == null) {
            mediation = new Mediation();
            caseData.setMediation(mediation);
        }

        MediationSuccessful mediationSuccessful = mediation.getMediationSuccessful();
        if (mediationSuccessful == null) {
            mediationSuccessful = new MediationSuccessful();
            mediation.setMediationSuccessful(mediationSuccessful);
        }
        mediationSuccessful.setMediationSettlementAgreedAt(settlementDate);
        return caseData;
    }
}
