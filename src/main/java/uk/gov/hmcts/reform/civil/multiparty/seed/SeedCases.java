package uk.gov.hmcts.reform.civil.multiparty.seed;

import uk.gov.hmcts.reform.civil.multiparty.entity.EngagementKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.entity.ClaimKind;
import uk.gov.hmcts.reform.civil.multiparty.entity.LegacySlot;

import uk.gov.hmcts.reform.civil.multiparty.entity.ResponseType;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger;
import uk.gov.hmcts.reform.civil.multiparty.service.CaseLedger.LineRequest;
import uk.gov.hmcts.reform.civil.multiparty.state.LineAction;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * The seed cases the proof of concept is shown with. The first three are the shapes Civil supports today; the rest
 * are shapes it cannot hold.
 */
public final class SeedCases {

    public static final String CLAIMANT_FIRM = "ORG-CLAIMANT";
    public static final String DEFENDANT_FIRM_A = "ORG-DEFENDANT-A";
    public static final String DEFENDANT_FIRM_B = "ORG-DEFENDANT-B";
    public static final String GROUP_FIRM = "ORG-GROUP";

    private SeedCases() {
    }

    public static SeedCase oneVOne(long caseReference, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        UUID claimant = seed.company("Northern Lettings Ltd", LegacySlot.APPLICANT1);
        UUID defendant = seed.company("Dale Joinery Ltd", LegacySlot.RESPONDENT1);
        seed.claim(ClaimKind.ORIGINAL, ClaimCategory.SPEC, null, "Unpaid invoices", "8500",
                   List.of(claimant), List.of(defendant), issuedAt);
        represent(seed, "Claimant LLP", CLAIMANT_FIRM, claimant, issuedAt);
        represent(seed, "Defence A LLP", DEFENDANT_FIRM_A, defendant, issuedAt);
        return seed;
    }

    /** One claimant against two defendants with different solicitors: the case that goes offline on divergence. */
    public static SeedCase oneVTwo(long caseReference, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        UUID claimant = seed.company("Northern Lettings Ltd", LegacySlot.APPLICANT1);
        UUID first = seed.company("Dale Joinery Ltd", LegacySlot.RESPONDENT1);
        UUID second = seed.company("Fell Roofing Ltd", LegacySlot.RESPONDENT2);
        seed.claim(ClaimKind.ORIGINAL, ClaimCategory.SPEC, null, "Defective works", "24000",
                   List.of(claimant), List.of(first, second), issuedAt);
        represent(seed, "Claimant LLP", CLAIMANT_FIRM, claimant, issuedAt);
        represent(seed, "Defence A LLP", DEFENDANT_FIRM_A, first, issuedAt);
        represent(seed, "Defence B LLP", DEFENDANT_FIRM_B, second, issuedAt);
        return seed;
    }

    public static SeedCase twoVOne(long caseReference, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        UUID first = seed.individual("Asha", "Patel", null, LegacySlot.APPLICANT1);
        UUID second = seed.individual("Tom", "Reid", null, LegacySlot.APPLICANT2);
        UUID defendant = seed.company("Dale Joinery Ltd", LegacySlot.RESPONDENT1);
        // each paid their own deposit, so each has their own claim and they need not move together
        seed.claim(ClaimKind.ORIGINAL, ClaimCategory.SPEC, null, "Deposits not returned", "3000",
                   List.of(first, second), List.of(defendant), issuedAt).setJointlyHeld(false);
        seed.engageFirm("Claimant LLP", CLAIMANT_FIRM, List.of(first, second), null, issuedAt.toLocalDate());
        represent(seed, "Defence A LLP", DEFENDANT_FIRM_A, defendant, issuedAt);
        return seed;
    }

    /** Fifty leaseholders with one firm, each with their own claim, against one defendant. */
    public static SeedCase manyClaimants(long caseReference, int claimants, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        List<UUID> leaseholders = IntStream.rangeClosed(1, claimants)
            .mapToObj(i -> seed.individual("Leaseholder", String.valueOf(i), null, null)).toList();
        UUID defendant = seed.company("Harbour Freeholds Ltd", null);
        seed.claim(ClaimKind.ORIGINAL, ClaimCategory.UNSPEC, null, "Cladding remediation costs", null,
                   leaseholders, List.of(defendant), issuedAt).setJointlyHeld(false);
        seed.engageFirm("Group Action LLP", GROUP_FIRM, leaseholders, null, issuedAt.toLocalDate());
        represent(seed, "Defence A LLP", DEFENDANT_FIRM_A, defendant, issuedAt);
        return seed;
    }

    /** One claimant against many defendants; every other defendant is unrepresented and signs in themselves. */
    public static SeedCase manyDefendants(long caseReference, int defendants, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        UUID claimant = seed.company("Northern Lettings Ltd", null);
        List<UUID> tenants = new ArrayList<>();
        for (int i = 1; i <= defendants; i++) {
            tenants.add(seed.individual("Tenant", String.valueOf(i), i % 2 == 0 ? "idam-tenant-" + i : null, null));
        }
        seed.claim(ClaimKind.ORIGINAL, ClaimCategory.SPEC, null, "Rent arrears, shared house", "40000",
                   List.of(claimant), tenants, issuedAt);
        represent(seed, "Claimant LLP", CLAIMANT_FIRM, claimant, issuedAt);
        for (int i = 0; i < tenants.size(); i += 2) {
            represent(seed, "Defence A LLP", DEFENDANT_FIRM_A, tenants.get(i), issuedAt);
        }
        return seed;
    }

    /**
     * A homeowner sues an architect, who counterclaims for fees and brings in the builder, who brings in the brick
     * supplier. The architect is a defendant on one claim and a claimant on two. One firm acts for the architect and
     * the builder on the main claim and the counterclaim, but not on the claim between them.
     */
    public static SeedCase constructionChain(long caseReference, LocalDateTime issuedAt) {
        SeedCase seed = new SeedCase(caseReference);
        UUID homeowner = seed.individual("Helen", "Marsh", "idam-homeowner", null);
        UUID architect = seed.company("Arc Design Ltd", null);
        UUID builder = seed.company("Stone Build Ltd", null);
        UUID supplier = seed.company("Kiln Bricks Ltd", null);

        ClaimEntity main = seed.claim(ClaimKind.ORIGINAL, ClaimCategory.UNSPEC, null, "Defective extension",
                                      null, List.of(homeowner), List.of(architect), issuedAt);
        ClaimEntity counterclaim = seed.claim(ClaimKind.COUNTERCLAIM, ClaimCategory.SPEC, main.getId(),
                                              "Unpaid design fees", "12000",
                                              List.of(architect), List.of(homeowner), issuedAt.plusDays(20));
        ClaimEntity contribution = seed.claim(ClaimKind.ADDITIONAL, ClaimCategory.UNSPEC, main.getId(),
                                              "Contribution for defective building work", null,
                                              List.of(architect), List.of(builder), issuedAt.plusDays(20));
        seed.claim(ClaimKind.ADDITIONAL, ClaimCategory.UNSPEC, contribution.getId(), "Defective bricks", null,
                   List.of(builder), List.of(supplier), issuedAt.plusDays(40));

        LocalDate from = issuedAt.toLocalDate();
        seed.engageFirm("Group Action LLP", GROUP_FIRM, List.of(architect, builder), main.getId(), from);
        seed.engageFirm("Group Action LLP", GROUP_FIRM, List.of(architect, builder), counterclaim.getId(), from);
        represent(seed, "Defence B LLP", DEFENDANT_FIRM_B, supplier, issuedAt);
        seed.engage(EngagementKind.EXPERT, "Dr Lee, structural engineer", null, "idam-expert", homeowner,
                    main.getId(), from, null);
        return seed;
    }

    /**
     * The construction chain part of the way through, so its four claims are at different points: the main claim is
     * defended and with a judge, the counterclaim is partly admitted, the contribution claim is served and its
     * response is late, and the claim against the supplier is not yet served.
     */
    public static SeedCase constructionChainInProgress(long caseReference, LocalDateTime now) {
        SeedCase seed = constructionChain(caseReference, now.minusDays(60));
        CaseLedger ledger = seed.ledger();
        List<ClaimEntity> claims = seed.graph().claimsInOrder();
        UUID main = seed.graph().lines(claims.get(0).getId()).get(0).getId();
        ledger.act(main, LineRequest.of(LineAction.SERVE, now.minusDays(56)));
        ledger.act(main, LineRequest.of(LineAction.RESPOND, now.minusDays(30)).responding(ResponseType.FULL_DEFENCE, null));
        ledger.act(main, LineRequest.of(LineAction.PROCEED, now.minusDays(21)));
        UUID counterclaim = seed.graph().lines(claims.get(1).getId()).get(0).getId();
        ledger.act(counterclaim, LineRequest.of(LineAction.RESPOND, now.minusDays(12))
            .responding(ResponseType.PART_ADMISSION, new BigDecimal("4000")));
        UUID contribution = seed.graph().lines(claims.get(2).getId()).get(0).getId();
        ledger.act(contribution, LineRequest.of(LineAction.SERVE, now.minusDays(35)));
        return seed;
    }

    private static void represent(SeedCase seed, String firmName, String organisationId, UUID partyId,
                                  LocalDateTime from) {
        seed.engage(EngagementKind.REPRESENTATIVE, firmName, organisationId, null, partyId, null,
                    from.toLocalDate(), null);
    }
}
