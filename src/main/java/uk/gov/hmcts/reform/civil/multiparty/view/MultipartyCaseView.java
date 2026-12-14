package uk.gov.hmcts.reform.civil.multiparty.view;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccess;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseAccessPolicy;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUserResolver;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.store.CaseParticipationStore;
import uk.gov.hmcts.reform.civil.service.Time;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * What {@code CivilCaseView} returns for a case on the new model: the stored blob, with the numbered fields projected
 * from the tables and the parties and claims the requesting user may see added. A case with no rows on the new model
 * is returned exactly as stored.
 */
@Component
@RequiredArgsConstructor
public class MultipartyCaseView {

    private final CaseParticipationStore store;
    private final CaseUserResolver users;
    private final Time time;
    private final CaseAccessPolicy policy = new CaseAccessPolicy();

    public Map<String, Object> project(long caseReference, Map<String, Object> storedCase) {
        Optional<CaseParticipation> participation = store.load(caseReference);
        if (participation.isEmpty()) {
            return storedCase;
        }
        return project(participation.get(), storedCase, users.currentReader(), time.now());
    }

    /** Separated from the loading so tests can call it with a seeded case and a chosen user. */
    public static Map<String, Object> project(CaseParticipation c, Map<String, Object> storedCase,
                                              Optional<CaseUser> user, LocalDateTime now) {
        Map<String, Object> out = NumberedFieldProjection.project(c, storedCase, now);
        // a load with no user behind it (a system event, indexing) gets the numbered fields only
        user.ifPresent(caseUser -> {
            CaseAccess access = new CaseAccessPolicy().evaluate(caseUser, c, now);
            out.putAll(ParticipationView.forUser(c, access, now));
            // CCD validates every field it is given against the definition, and mpClaims (a structured list the
            // service's own screens have no need of) has none, so only the defined fields go to CCD
            out.remove(ParticipationView.CLAIMS);
        });
        return out;
    }

    public CaseAccessPolicy policy() {
        return policy;
    }
}
