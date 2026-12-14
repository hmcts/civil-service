package uk.gov.hmcts.reform.civil.multiparty.store;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;

import java.util.Optional;

/**
 * Loads and saves a case's rows on the new model. One query per table, keyed by case reference.
 *
 * <p>Concurrency: writes made from a CCD event or a system event run inside the decentralised runtime's transaction,
 * which holds a lock on the case, so two events cannot interleave on one case. The {@code version} columns catch any
 * writer that bypasses that lock.
 */
@Service
@RequiredArgsConstructor
public class CaseParticipationStore {

    private final CaseRecordRepository caseRecords;
    private final PartyRepository parties;
    private final ClaimRepository claims;
    private final ClaimPartyRepository positions;
    private final PartyGroupRepository groups;
    private final AgentRepository agents;
    private final AppointmentRepository appointments;
    private final JudgmentRepository judgments;

    @Transactional(readOnly = true)
    public Optional<CaseParticipation> load(long caseReference) {
        return caseRecords.findById(caseReference).map(record -> CaseParticipation.builder(caseReference)
            .caseRecord(record)
            .parties(parties.findByCaseReference(caseReference))
            .claims(claims.findByCaseReference(caseReference))
            .positions(positions.findByCaseReference(caseReference))
            .groups(groups.findByCaseReference(caseReference))
            .agents(agents.findByCaseReference(caseReference))
            .appointments(appointments.findByCaseReference(caseReference))
            .judgments(judgments.findByCaseReference(caseReference))
            .build());
    }

    public boolean exists(long caseReference) {
        return caseRecords.existsById(caseReference);
    }

    /** Saves every row, parents before children so the foreign keys hold as each insert is flushed. */
    @Transactional
    public void save(CaseParticipation participation) {
        caseRecords.save(participation.caseRecord());
        parties.saveAll(participation.parties());
        claims.saveAll(participation.claims());
        positions.saveAll(participation.positions());
        groups.saveAll(participation.groups());
        agents.saveAll(participation.agents());
        appointments.saveAll(participation.appointments());
        judgments.saveAll(participation.judgments());
    }
}
