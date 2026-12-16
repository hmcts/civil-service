package uk.gov.hmcts.reform.civil.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.ccd.sdk.CaseView;
import uk.gov.hmcts.ccd.sdk.CaseViewRequest;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphLoader;
import uk.gov.hmcts.reform.civil.multiparty.view.LegacyProjection;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static uk.gov.hmcts.reform.civil.CaseDefinitionConstants.CASE_TYPE;

/**
 * Returns decentralised CIVIL cases to CCD as they were stored, as CCD returns the cases it keeps. Typing the view as
 * a map keeps case data out of this service's models, which do not round-trip every field.
 */
@Component
@ConditionalOnProperty(name = "civil.decentralised.enabled", havingValue = "true")
public class CivilCaseView implements CaseView<Map<String, Object>, CaseState> {

    private final ObjectProvider<CaseGraphLoader> multiparty;

    public CivilCaseView(ObjectProvider<CaseGraphLoader> multiparty) {
        this.multiparty = multiparty;
    }

    @Override
    public Set<String> caseTypeIds() {
        return Set.of(CASE_TYPE);
    }

    /**
     * A case that has parties and claims in the multiparty tables has its numbered party fields rebuilt from them, so
     * the tables are the one place they are kept. A case with none is returned as stored.
     */
    @Override
    public Map<String, Object> getCase(CaseViewRequest<CaseState> request, Map<String, Object> storedCase) {
        CaseGraphLoader loader = multiparty.getIfAvailable();
        if (loader == null) {
            return storedCase;
        }
        Map<String, Object> projected = LegacyProjection.project(loader.load(request.caseRef()));
        if (projected.isEmpty()) {
            return storedCase;
        }
        Map<String, Object> merged = new LinkedHashMap<>(storedCase);
        merged.putAll(projected);
        return merged;
    }
}
