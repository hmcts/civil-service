package uk.gov.hmcts.reform.civil.multiparty.model;

import uk.gov.hmcts.reform.civil.multiparty.state.PositionState;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory.SPECIFIED;
import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory.UNSPECIFIED;

/**
 * Cases that exercise the model's shapes, used by the tests, the demo screens and the seeding endpoint. References
 * are valid CCD references (Luhn check digit). Organisation
 * ids are made-up PRD ids; the IDAM ids are the ones the demo screens sign in as.
 */
public final class SeedCases {

    public static final long COACH_TRIP = 1_800_000_000_000_018L;
    public static final long MOTORWAY_PILE_UP = 1_800_000_000_000_026L;
    public static final long ARCHITECT_CHAIN = 1_800_000_000_000_034L;
    public static final long ONE_V_ONE = 1_800_000_000_000_117L;
    public static final long ONE_V_TWO_SAME_REP = 1_800_000_000_000_125L;
    public static final long ONE_V_TWO_TWO_REPS = 1_800_000_000_000_133L;
    public static final long TWO_V_ONE = 1_800_000_000_000_141L;

    public static final String ORG_PASSENGERS_FIRM = "ORG-PENNINE";
    public static final String ORG_PASSENGERS_SECOND_FIRM = "ORG-HARBOUR";
    public static final String ORG_HOLIDAY_CO_FIRM = "ORG-MERIDIAN";
    public static final String ORG_PILE_UP_CLAIMANT_FIRM = "ORG-CARTWRIGHT";
    public static final String ORG_INSURER_A_FIRM = "ORG-ALDGATE";
    public static final String ORG_INSURER_B_FIRM = "ORG-BRAMLEY";
    public static final String ORG_HOMEOWNER_FIRM = "ORG-HOLLIS";
    public static final String ORG_ARCHITECT_FIRM = "ORG-ASHDOWN";
    public static final String ORG_BUILDER_FIRM = "ORG-BRENNAN";
    public static final String ORG_SUPPLIER_FIRM = "ORG-STOWE";
    public static final String ORG_CLAIMANT_FIRM = "ORG-CLAIMANT";
    public static final String ORG_DEFENDANT_FIRM = "ORG-DEFENDANT-1";
    public static final String ORG_DEFENDANT_2_FIRM = "ORG-DEFENDANT-2";

    /** An unrepresented defendant in the pile-up, for the citizen slice. */
    public static final String CITIZEN_DEFENDANT_IDAM_ID = "citizen-pile-up-defendant-22";

    private static final LocalDateTime SEEDED = LocalDateTime.of(2026, 12, 1, 10, 0);

    private SeedCases() {
    }

    public static List<CaseParticipation> all() {
        return List.of(coachTrip(), motorwayPileUp(), architectChain(), oneVOne(), oneVTwo(true), oneVTwo(false),
            twoVOne());
    }

    /**
     * Fifty-two coach passengers against a holiday company on one claim; the company brings in the coach operator.
     * One firm acts for a group of 40 passengers, another for the other 12.
     */
    public static CaseParticipation coachTrip() {
        ParticipationBuilder b = ParticipationBuilder.forCase(COACH_TRIP, SEEDED);
        List<PartyEntity> passengers = new ArrayList<>();
        for (int i = 1; i <= 52; i++) {
            passengers.add(b.individual("Passenger", String.format("%02d", i)));
        }
        PartyEntity holidayCo = b.company("Sunward Holidays Ltd");
        final PartyEntity coachCo = b.company("Dales Coaches Ltd");

        ClaimEntity claim = b.claim(UNSPECIFIED, null, "Personal injury: coach accident on the A66, 3 June 2026");
        passengers.forEach(passenger -> b.claimant(claim, passenger));
        b.defendant(claim, holidayCo);
        ClaimEntity contribution = b.additionalClaim(claim, UNSPECIFIED, null, "Contribution and indemnity");
        b.claimant(contribution, holidayCo);
        b.defendant(contribution, coachCo);

        PartyGroupEntity first40 = b.group("Passengers represented by Pennine Law", passengers.subList(0, 40));
        PartyGroupEntity last12 = b.group("Passengers represented by Harbour Solicitors", passengers.subList(40, 52));
        b.appoint(b.representative("Pennine Law LLP", ORG_PASSENGERS_FIRM), first40, claim);
        b.appoint(b.representative("Harbour Solicitors", ORG_PASSENGERS_SECOND_FIRM), last12, claim);
        b.appoint(b.representative("Meridian Legal", ORG_HOLIDAY_CO_FIRM), holidayCo, claim, contribution);
        b.appoint(b.expert("Dr A Orthopaedic"), first40, claim);
        return b.build();
    }

    /**
     * One driver against 22 others after a motorway pile-up, with defendants at different steps. Aldgate acts for 14
     * defendants (one group) on the main claim and on a contribution claim between two of them; defendant 22 is
     * unrepresented.
     */
    public static CaseParticipation motorwayPileUp() {
        ParticipationBuilder b = ParticipationBuilder.forCase(MOTORWAY_PILE_UP, SEEDED);
        PartyEntity claimant = b.individual("Morgan", "Hale");
        List<PartyEntity> drivers = new ArrayList<>();
        for (int i = 1; i <= 22; i++) {
            drivers.add(b.individual("Driver", String.format("%02d", i)));
        }
        drivers.get(21).setIdamUserId(CITIZEN_DEFENDANT_IDAM_ID);

        ClaimEntity claim = b.claim(UNSPECIFIED, null, "Damages: M6 multiple collision, junction 16, 9 May 2026");
        b.claimant(claim, claimant);
        List<ClaimPartyEntity> defendants = drivers.stream().map(driver -> b.defendant(claim, driver)).toList();
        // drivers 01-03 have defended, 04 has admitted liability, 05 has defended and the claimant goes on against them
        for (int i = 0; i < 3; i++) {
            responded(defendants.get(i), ResponseType.FULL_DEFENCE);
        }
        responded(defendants.get(3), ResponseType.FULL_ADMISSION);
        responded(defendants.get(4), ResponseType.FULL_DEFENCE)
            .setState(PositionState.PROCEEDING)
            .setDeadline(null)
            .setClaimantDecision(ClaimantDecision.PROCEED);

        // driver 03 says drivers 04 and 05 caused it (CPR 20.6 contribution between co-defendants)
        ClaimEntity contribution = b.additionalClaim(claim, UNSPECIFIED, null, "Contribution from co-defendants");
        b.claimant(contribution, drivers.get(2));
        b.defendant(contribution, drivers.get(3));
        b.defendant(contribution, drivers.get(4));

        b.appoint(b.representative("Cartwright Solicitors", ORG_PILE_UP_CLAIMANT_FIRM), claimant, claim);
        PartyGroupEntity insurerA = b.group("Aldgate Insurance policyholders", drivers.subList(0, 14));
        b.appoint(b.representative("Aldgate Legal", ORG_INSURER_A_FIRM), insurerA, claim, contribution);
        PartyGroupEntity insurerB = b.group("Bramley Mutual policyholders", drivers.subList(14, 19));
        b.appoint(b.representative("Bramley & Co", ORG_INSURER_B_FIRM), insurerB, claim);
        b.appoint(b.witness("PC J Rowe"), claimant, claim);
        return b.build();
    }

    /**
     * The architect's example: homeowner v architect; the architect brings in the builder; the builder brings in the
     * brick supplier; the supplier counterclaims against the builder for an unpaid invoice.
     */
    public static CaseParticipation architectChain() {
        ParticipationBuilder b = ParticipationBuilder.forCase(ARCHITECT_CHAIN, SEEDED);
        PartyEntity homeowner = b.individual("Priya", "Shah");
        PartyEntity architect = b.company("Ashby Design Partnership");
        PartyEntity builder = b.company("Kerr Build Ltd");
        PartyEntity supplier = b.company("Northern Brick Co");

        ClaimEntity main = b.claim(UNSPECIFIED, null, "Failed rear extension: negligent design");
        b.claimant(main, homeowner);
        b.defendant(main, architect);
        ClaimEntity architectVBuilder = b.additionalClaim(main, UNSPECIFIED, null, "Contribution: defective build");
        b.claimant(architectVBuilder, architect);
        b.defendant(architectVBuilder, builder);
        ClaimEntity builderVSupplier = b.additionalClaim(architectVBuilder, UNSPECIFIED, null,
            "Contribution: defective bricks");
        b.claimant(builderVSupplier, builder);
        b.defendant(builderVSupplier, supplier);
        ClaimEntity supplierCounterclaim = b.counterclaim(builderVSupplier, SPECIFIED, "18450.00",
            "Unpaid invoice INV-2291");
        b.claimant(supplierCounterclaim, supplier);
        b.defendant(supplierCounterclaim, builder);

        b.appoint(b.representative("Hollis Legal", ORG_HOMEOWNER_FIRM), homeowner, main);
        b.appoint(b.representative("Ashdown Solicitors", ORG_ARCHITECT_FIRM), architect, main, architectVBuilder);
        b.appoint(b.representative("Brennan LLP", ORG_BUILDER_FIRM), builder, architectVBuilder, builderVSupplier,
            supplierCounterclaim);
        b.appoint(b.representative("Stowe & Partners", ORG_SUPPLIER_FIRM), supplier, builderVSupplier,
            supplierCounterclaim);
        b.appoint(b.expert("M Tanaka (structural engineer)"), homeowner, main);
        return b.build();
    }

    public static CaseParticipation oneVOne() {
        ParticipationBuilder b = ParticipationBuilder.forCase(ONE_V_ONE, SEEDED);
        PartyEntity claimant = slot(b.individual("Alex", "Claimant"), LegacySlot.APPLICANT_1);
        PartyEntity defendant = slot(b.company("Defendant One Ltd"), LegacySlot.RESPONDENT_1);
        ClaimEntity claim = b.claim(SPECIFIED, "4500.00", "Unpaid invoice");
        b.claimant(claim, claimant);
        b.defendant(claim, defendant);
        b.appoint(b.representative("Claimant Firm", ORG_CLAIMANT_FIRM), claimant, claim);
        b.appoint(b.representative("Defendant Firm", ORG_DEFENDANT_FIRM), defendant, claim);
        return b.build();
    }

    /** One claimant against two defendants, with one firm for both (a group) or a firm each. */
    public static CaseParticipation oneVTwo(boolean sameRepresentative) {
        ParticipationBuilder b = ParticipationBuilder.forCase(
            sameRepresentative ? ONE_V_TWO_SAME_REP : ONE_V_TWO_TWO_REPS, SEEDED);
        PartyEntity claimant = slot(b.individual("Alex", "Claimant"), LegacySlot.APPLICANT_1);
        PartyEntity first = slot(b.individual("Dana", "First"), LegacySlot.RESPONDENT_1);
        PartyEntity second = slot(b.individual("Eli", "Second"), LegacySlot.RESPONDENT_2);
        ClaimEntity claim = b.claim(UNSPECIFIED, null, "Road traffic accident");
        b.claimant(claim, claimant);
        b.defendant(claim, first);
        b.defendant(claim, second);
        b.appoint(b.representative("Claimant Firm", ORG_CLAIMANT_FIRM), claimant, claim);
        if (sameRepresentative) {
            PartyGroupEntity both = b.group("Defendants represented by Defendant Firm", List.of(first, second));
            b.appoint(b.representative("Defendant Firm", ORG_DEFENDANT_FIRM), both, claim);
        } else {
            b.appoint(b.representative("Defendant Firm", ORG_DEFENDANT_FIRM), first, claim);
            b.appoint(b.representative("Second Defendant Firm", ORG_DEFENDANT_2_FIRM), second, claim);
        }
        return b.build();
    }

    public static CaseParticipation twoVOne() {
        ParticipationBuilder b = ParticipationBuilder.forCase(TWO_V_ONE, SEEDED);
        PartyEntity first = slot(b.individual("Alex", "Claimant"), LegacySlot.APPLICANT_1);
        PartyEntity second = slot(b.company("Second Claimant Ltd"), LegacySlot.APPLICANT_2);
        PartyEntity defendant = slot(b.company("Defendant One Ltd"), LegacySlot.RESPONDENT_1);
        ClaimEntity claim = b.claim(SPECIFIED, "12000.00", "Goods not delivered");
        b.claimant(claim, first);
        b.claimant(claim, second);
        b.defendant(claim, defendant);
        PartyGroupEntity claimants = b.group("Claimants represented by Claimant Firm", List.of(first, second));
        b.appoint(b.representative("Claimant Firm", ORG_CLAIMANT_FIRM), claimants, claim);
        b.appoint(b.representative("Defendant Firm", ORG_DEFENDANT_FIRM), defendant, claim);
        return b.build();
    }

    private static PartyEntity slot(PartyEntity party, LegacySlot slot) {
        return party.setLegacySlot(slot).setLegacyPartyId(slot.field() + "-party-id");
    }

    private static ClaimPartyEntity responded(ClaimPartyEntity position, ResponseType type) {
        return position.setState(PositionState.AWAITING_CLAIMANT_DECISION)
            .setResponseType(type)
            .setResponded(SEEDED.plusDays(10))
            .setDeadline(SEEDED.plusDays(10 + 28));
    }
}
