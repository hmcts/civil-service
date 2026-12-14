package uk.gov.hmcts.reform.civil.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.CaseView;
import uk.gov.hmcts.ccd.sdk.CaseViewRequest;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyCaseView;

import java.util.Map;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * Returns decentralised CIVIL cases to CCD as they were stored, as CCD returns the cases it keeps. Typing the view as
 * a map keeps case data out of this service's models, which do not round-trip every field.
 *
 * <p>A case on the multiparty PoC model (CFTD-109) also gets its numbered party fields projected from the
 * {@code multiparty} tables, and the claims and parties the requesting user may see.
 */
@Component
@ConditionalOnProperty(name = "civil.decentralised.enabled", havingValue = "true")
@RequiredArgsConstructor
public class CivilCaseView implements CaseView<Map<String, Object>, CaseState> {

    private final MultipartyCaseView multipartyCaseView;

    @Override
    public Set<String> caseTypeIds() {
        return Set.of(CASE_TYPE);
    }

    @Override
    public Map<String, Object> getCase(CaseViewRequest<CaseState> request, Map<String, Object> storedCase) {
        return multipartyCaseView.project(request.caseRef(), storedCase);
    }
}
