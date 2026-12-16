package uk.gov.hmcts.reform.civil.multiparty.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.reform.civil.multiparty.access.AccessDeniedOnCaseException;
import uk.gov.hmcts.reform.civil.multiparty.access.CaseUser;
import uk.gov.hmcts.reform.civil.multiparty.controller.MultipartyController.ActionBody;
import uk.gov.hmcts.reform.civil.multiparty.graph.CaseGraphStore;
import uk.gov.hmcts.reform.civil.multiparty.seed.SeedCases;
import uk.gov.hmcts.reform.civil.multiparty.service.ActionNotAllowedException;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.service.MultipartyCaseService;
import uk.gov.hmcts.reform.civil.multiparty.view.MultipartyView;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The proof-of-concept screens and their seed data, for showing the model without ExUI or IDAM. The caller chooses
 * who to be, so this exists only where testing support is switched on and the demo is asked for by name. Every read
 * and write still goes through the same service and access policy as the real endpoints.
 */
@RestController
@Profile("!contract-test")
@ConditionalOnExpression("${testing.support.enabled:false} and ${multiparty.demo.enabled:false}")
@RequestMapping("/testing-support/multiparty")
@RequiredArgsConstructor
public class MultipartyDemoController {

    public record Persona(String id, String label, String kind) {
    }

    public record DemoCase(long reference, String label) {
    }

    private static final Map<String, CaseUser> USERS = new LinkedHashMap<>();
    private static final List<Persona> PERSONAS = List.of(
        persona("claimant-llp", "Claimant LLP (solicitor)", "solicitor",
                CaseUser.professional("u-claimant", SeedCases.CLAIMANT_FIRM)),
        persona("defence-a", "Defence A LLP (solicitor)", "solicitor",
                CaseUser.professional("u-defence-a", SeedCases.DEFENDANT_FIRM_A)),
        persona("defence-b", "Defence B LLP (solicitor)", "solicitor",
                CaseUser.professional("u-defence-b", SeedCases.DEFENDANT_FIRM_B)),
        persona("group-firm", "Group Action LLP (solicitor)", "solicitor",
                CaseUser.professional("u-group", SeedCases.GROUP_FIRM)),
        persona("tenant-4", "Tenant 4 (unrepresented defendant)", "citizen", CaseUser.person("idam-tenant-4")),
        persona("homeowner", "Helen Marsh (unrepresented)", "citizen", CaseUser.person("idam-homeowner")),
        persona("court", "Court staff", "court", CaseUser.courtUser("u-court")));
    private static final List<DemoCase> CASES = List.of(
        new DemoCase(1900000000000001L, "1 v 1"),
        new DemoCase(1900000000000002L, "1 v 2, two defence firms"),
        new DemoCase(1900000000000003L, "2 v 1"),
        new DemoCase(1900000000000004L, "50 claimants v 1"),
        new DemoCase(1900000000000005L, "1 v 20 defendants"),
        new DemoCase(1900000000000006L, "Four linked claims: counterclaim and additional claims"));

    private final MultipartyCaseService service;
    private final CaseGraphStore store;

    @GetMapping(produces = MediaType.TEXT_HTML_VALUE)
    public String page() throws IOException {
        return new ClassPathResource("multiparty-demo/index.html").getContentAsString(StandardCharsets.UTF_8);
    }

    @GetMapping("/setup")
    public Map<String, Object> setup() {
        return Map.of("personas", PERSONAS, "cases", CASES);
    }

    /** Puts the seed cases back to how they start. */
    @PostMapping("/seed")
    public Map<String, Object> seed() {
        LocalDateTime recent = LocalDateTime.now().minusDays(5);
        CASES.forEach(c -> store.delete(c.reference()));
        store.save(SeedCases.oneVOne(CASES.get(0).reference(), recent).graph());
        store.save(SeedCases.oneVTwo(CASES.get(1).reference(), recent).graph());
        store.save(SeedCases.twoVOne(CASES.get(2).reference(), recent).graph());
        LocalDateTime overdue = LocalDateTime.now().minusDays(35);
        store.save(SeedCases.manyClaimants(CASES.get(3).reference(), 50, overdue).graph());
        store.save(SeedCases.manyDefendants(CASES.get(4).reference(), 20, overdue).graph());
        store.save(SeedCases.constructionChain(CASES.get(5).reference(), LocalDateTime.now().minusDays(45)).graph());
        return setup();
    }

    /**
     * Gives a case that exists in CCD the parties and claims of a seed case (one against two, or the four linked claims), so the screens can be
     * opened on it from Manage Cases.
     */
    @PostMapping("/seed/{caseReference}")
    public Map<String, Object> seed(@PathVariable long caseReference,
                                    @RequestParam(name = "shape", defaultValue = "oneVTwo") String shape) {
        store.delete(caseReference);
        store.save("chain".equals(shape)
                       ? SeedCases.constructionChainInProgress(caseReference, LocalDateTime.now()).graph()
                       : SeedCases.oneVTwo(caseReference, LocalDateTime.now().minusDays(5)).graph());
        return Map.of("caseReference", caseReference);
    }

    @GetMapping("/cases/{caseReference}")
    public MultipartyView view(@PathVariable long caseReference, @RequestParam("as") String persona) {
        return service.view(caseReference, user(persona), LocalDateTime.now());
    }

    @PostMapping("/cases/{caseReference}/lines/{lineId}/actions")
    public MultipartyView act(@PathVariable long caseReference, @PathVariable UUID lineId,
                              @RequestParam("as") String persona, @RequestBody ActionBody body) {
        LineRequest request = new LineRequest(
            body.action(), body.claimantPartyIds() == null ? Set.of() : body.claimantPartyIds(),
            body.responseType(), body.amountAdmitted(), body.extensionDays() == null ? 0 : body.extensionDays(),
            Boolean.TRUE.equals(body.otherClaimantsConsent()), body.outcome(), LocalDateTime.now());
        return service.act(caseReference, lineId, request, user(persona));
    }

    @ExceptionHandler(AccessDeniedOnCaseException.class)
    public ResponseEntity<Map<String, String>> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(Map.of("error", "This user has no access to this case."));
    }

    @ExceptionHandler(ActionNotAllowedException.class)
    public ResponseEntity<Map<String, String>> notAllowed(ActionNotAllowedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
    }

    private static CaseUser user(String persona) {
        CaseUser user = USERS.get(persona);
        if (user == null) {
            throw new AccessDeniedOnCaseException();
        }
        return user;
    }

    private static Persona persona(String id, String label, String kind, CaseUser user) {
        USERS.put(id, user);
        return new Persona(id, label, kind);
    }
}
