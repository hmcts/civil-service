package uk.gov.hmcts.reform.civil.multiparty.state;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.reform.civil.enums.CaseState;
import uk.gov.hmcts.reform.civil.multiparty.model.CaseParticipation;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimPartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ClaimantDecision;
import uk.gov.hmcts.reform.civil.multiparty.model.JudgmentKind;
import uk.gov.hmcts.reform.civil.multiparty.model.Outcome;
import uk.gov.hmcts.reform.civil.multiparty.model.ParticipationBuilder;
import uk.gov.hmcts.reform.civil.multiparty.model.PartyEntity;
import uk.gov.hmcts.reform.civil.multiparty.model.ResponseType;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory.SPECIFIED;
import static uk.gov.hmcts.reform.civil.multiparty.model.ClaimCategory.UNSPECIFIED;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.ACTIVE;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_CLAIMANT_DECISION;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_PARTICULARS;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.AWAITING_RESPONSE;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.ENDED;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.NOT_SERVED;
import static uk.gov.hmcts.reform.civil.multiparty.state.PositionState.PROCEEDING;

/**
 * Replays known journeys through the model (CFTD-111 acceptance criteria). Each test drives the engine the way the
 * events would, and checks the position states, the claim state and the derived CCD case state.
 */
class JourneyReplayTest {

    private static final LocalDateTime ISSUED = LocalDateTime.of(2026, 1, 5, 9, 0);

    private final ClaimEngine engine = new ClaimEngine();

    /** One claimant against one defendant, unserved. */
    private static final class OneVOne {
        final CaseParticipation cp;
        final ClaimEntity claim;
        final PartyEntity claimant;
        final PartyEntity defendant;

        OneVOne(ClaimCategory category, String amount) {
            ParticipationBuilder b = ParticipationBuilder.forCase(1L, ISSUED);
            claimant = b.individual("Ann", "Claimant");
            defendant = b.company("Defendant Ltd");
            claim = b.claim(category, amount, "replay");
            b.claimant(claim, claimant);
            b.addPosition(claim, defendant, uk.gov.hmcts.reform.civil.multiparty.model.Capacity.DEFENDANT, NOT_SERVED)
                .setDeadline(ISSUED.plusMonths(4));
            cp = b.build();
        }

        ClaimPartyEntity defendantPosition() {
            return cp.position(claim.getId(), defendant.getId()).orElseThrow();
        }

        ClaimPartyEntity claimantPosition() {
            return cp.position(claim.getId(), claimant.getId()).orElseThrow();
        }

        CaseState ccdState() {
            return CaseStateDeriver.derive(cp, null);
        }
    }

    @Nested
    class OneVOneSpecified {

        private OneVOne served() {
            OneVOne x = new OneVOne(SPECIFIED, "4500.00");
            assertThat(x.ccdState()).isEqualTo(CaseState.CASE_ISSUED);
            engine.serveClaimForm(x.cp, x.claim.getId(), x.defendant.getId(), false, ISSUED.plusDays(1));
            // a specified claim's particulars go with the claim form, so there is no particulars step
            assertThat(x.defendantPosition().getState()).isEqualTo(AWAITING_RESPONSE);
            assertThat(x.ccdState()).isEqualTo(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);
            return x;
        }

        @Test
        void defenceThenClaimantProceedsGoesToMediationForASmallClaim() {
            OneVOne x = served();
            engine.respond(x.cp, x.claim.getId(), x.defendant.getId(), ResponseType.FULL_DEFENCE, null,
                ISSUED.plusDays(10));
            assertThat(x.defendantPosition().getState()).isEqualTo(AWAITING_CLAIMANT_DECISION);
            assertThat(x.ccdState()).isEqualTo(CaseState.AWAITING_APPLICANT_INTENTION);

            engine.decide(x.cp, x.claim.getId(), x.defendant.getId(), ClaimantDecision.PROCEED, ISSUED.plusDays(20));

            assertThat(x.defendantPosition().getState()).isEqualTo(PROCEEDING);
            assertThat(x.claim.getState()).isEqualTo(ClaimState.IN_MEDIATION);
            assertThat(x.ccdState()).isEqualTo(CaseState.IN_MEDIATION);
        }

        @Test
        void fullAdmissionAcceptedEndsWithJudgmentByAdmission() {
            OneVOne x = served();
            engine.respond(x.cp, x.claim.getId(), x.defendant.getId(), ResponseType.FULL_ADMISSION, null,
                ISSUED.plusDays(10));
            engine.decide(x.cp, x.claim.getId(), x.defendant.getId(), ClaimantDecision.ACCEPT_ADMISSION,
                ISSUED.plusDays(12));

            assertThat(x.defendantPosition().getState()).isEqualTo(ENDED);
            assertThat(x.defendantPosition().getOutcome()).isEqualTo(Outcome.JUDGMENT_BY_ADMISSION);
            assertThat(x.cp.judgments()).singleElement().satisfies(judgment -> {
                assertThat(judgment.getKind()).isEqualTo(JudgmentKind.ADMISSION);
                assertThat(judgment.getAmount()).isEqualByComparingTo("4500.00");
                assertThat(judgment.getInFavourOfPartyIds()).containsExactly(x.claimant.getId());
            });
            assertThat(x.claim.getState()).isEqualTo(ClaimState.ENDED);
            assertThat(x.claimantPosition().getState()).isEqualTo(ENDED);
            assertThat(x.ccdState()).isEqualTo(CaseState.CLOSED);
        }

        @Test
        void noResponseLetsTheClaimantHaveDefaultJudgmentOnlyAfterTheDeadline() {
            OneVOne x = served();
            assertThatThrownBy(() -> engine.requestDefaultJudgment(x.cp, x.claim.getId(), x.defendant.getId(),
                ISSUED.plusDays(10)))
                .isInstanceOf(TransitionRefused.class)
                .hasMessageContaining("time expired");

            engine.requestDefaultJudgment(x.cp, x.claim.getId(), x.defendant.getId(), ISSUED.plusDays(20));

            assertThat(x.defendantPosition().getState()).isEqualTo(ENDED);
            assertThat(x.defendantPosition().getOutcome()).isEqualTo(Outcome.DEFAULT_JUDGMENT);
            assertThat(x.cp.judgments()).singleElement()
                .satisfies(judgment -> assertThat(judgment.getKind()).isEqualTo(JudgmentKind.DEFAULT));
            assertThat(x.claim.getState()).isEqualTo(ClaimState.ENDED);
        }

        @Test
        void breathingSpaceBlocksDefaultJudgment() {
            OneVOne x = served();
            engine.enterBreathingSpace(x.cp, x.defendant.getId());
            assertThatThrownBy(() -> engine.requestDefaultJudgment(x.cp, x.claim.getId(), x.defendant.getId(),
                ISSUED.plusDays(20)))
                .isInstanceOf(TransitionRefused.class);
            engine.liftBreathingSpace(x.cp, x.defendant.getId());
            engine.requestDefaultJudgment(x.cp, x.claim.getId(), x.defendant.getId(), ISSUED.plusDays(20));
            assertThat(x.defendantPosition().getState()).isEqualTo(ENDED);
        }
    }

    @Nested
    class OneVOneUnspecified {

        private OneVOne served() {
            OneVOne x = new OneVOne(UNSPECIFIED, null);
            engine.serveClaimForm(x.cp, x.claim.getId(), x.defendant.getId(), false, ISSUED.plusDays(1));
            assertThat(x.defendantPosition().getState()).isEqualTo(AWAITING_PARTICULARS);
            assertThat(x.ccdState()).isEqualTo(CaseState.AWAITING_CASE_DETAILS_NOTIFICATION);
            engine.serveParticulars(x.cp, x.claim.getId(), x.defendant.getId(), ISSUED.plusDays(5));
            assertThat(x.defendantPosition().getState()).isEqualTo(AWAITING_RESPONSE);
            return x;
        }

        @Test
        void acknowledgingAndAgreeingAnExtensionMoveTheDeadlineNotTheState() {
            OneVOne x = served();
            final LocalDateTime first = x.defendantPosition().getDeadline();
            engine.acknowledge(x.cp, x.claim.getId(), x.defendant.getId(), ISSUED.plusDays(6));
            engine.agreeExtension(x.cp, x.claim.getId(), x.defendant.getId(), 28, ISSUED.plusDays(7));

            assertThat(x.defendantPosition().getState()).isEqualTo(AWAITING_RESPONSE);
            assertThat(x.defendantPosition().getDeadline()).isEqualTo(first.plusDays(14 + 28));
            assertThatThrownBy(() -> engine.acknowledge(x.cp, x.claim.getId(), x.defendant.getId(),
                ISSUED.plusDays(8))).isInstanceOf(TransitionRefused.class);
        }

        @Test
        void defenceThenClaimantProceedsStartsCaseManagement() {
            OneVOne x = served();
            engine.respond(x.cp, x.claim.getId(), x.defendant.getId(), ResponseType.FULL_DEFENCE, null,
                ISSUED.plusDays(15));
            engine.decide(x.cp, x.claim.getId(), x.defendant.getId(), ClaimantDecision.PROCEED, ISSUED.plusDays(30));

            assertThat(x.claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
            assertThat(x.ccdState()).isEqualTo(CaseState.JUDICIAL_REFERRAL);
        }

        @Test
        void admissionOfLiabilityAcceptedGoesOnForTheCourtToDecideTheAmount() {
            OneVOne x = served();
            engine.respond(x.cp, x.claim.getId(), x.defendant.getId(), ResponseType.FULL_ADMISSION, null,
                ISSUED.plusDays(15));
            engine.decide(x.cp, x.claim.getId(), x.defendant.getId(), ClaimantDecision.ACCEPT_ADMISSION,
                ISSUED.plusDays(16));

            assertThat(x.defendantPosition().getState()).isEqualTo(PROCEEDING);
            assertThat(x.claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        }

        @Test
        void noResponseGivesJudgmentForAnAmountToBeDecided() {
            OneVOne x = served();
            engine.requestDefaultJudgment(x.cp, x.claim.getId(), x.defendant.getId(), ISSUED.plusDays(30));

            assertThat(x.defendantPosition().getState()).isEqualTo(PROCEEDING);
            assertThat(x.cp.judgments()).singleElement()
                .satisfies(judgment -> assertThat(judgment.getAmount()).isNull());
            assertThat(x.claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        }

        @Test
        void claimFormNotServedInFourMonthsEnds() {
            OneVOne x = new OneVOne(UNSPECIFIED, null);
            assertThatThrownBy(() -> engine.serveClaimForm(x.cp, x.claim.getId(), x.defendant.getId(), true,
                ISSUED.plusMonths(4).plusDays(1))).isInstanceOf(TransitionRefused.class);
            engine.end(x.cp, x.claim.getId(), x.defendant.getId(), Outcome.CLAIM_FORM_EXPIRED, false,
                ISSUED.plusMonths(4).plusDays(1));
            assertThat(x.claim.getState()).isEqualTo(ClaimState.ENDED);
            assertThat(x.ccdState()).isEqualTo(CaseState.CASE_DISMISSED);
        }
    }

    @Test
    void oneVTwoDefendantsRespondDifferentlyAndTheCaseStaysOnline() {
        ParticipationBuilder b = ParticipationBuilder.forCase(2L, ISSUED);
        PartyEntity claimant = b.individual("Ann", "Claimant");
        final PartyEntity first = b.individual("Dan", "First");
        final PartyEntity second = b.individual("Eve", "Second");
        ClaimEntity claim = b.claim(SPECIFIED, "30000.00", "1v2");
        b.claimant(claim, claimant);
        b.defendant(claim, first);
        b.defendant(claim, second);
        CaseParticipation c = b.build();

        engine.respond(c, claim.getId(), first.getId(), ResponseType.FULL_DEFENCE, null, ISSUED.plusDays(5));
        // the claimant can decide on the first defendant while the second is still in time
        assertThat(engine.availableTo(c, c.position(claim.getId(), second.getId()).orElseThrow(), ISSUED.plusDays(5)))
            .contains(DefendantMachine.Trigger.RESPOND);
        assertThat(CaseStateDeriver.derive(c, null)).isEqualTo(CaseState.AWAITING_RESPONDENT_ACKNOWLEDGEMENT);
        engine.decide(c, claim.getId(), first.getId(), ClaimantDecision.PROCEED, ISSUED.plusDays(6));
        assertThat(claim.getState()).as("second defendant still in time").isEqualTo(ClaimState.ISSUED);

        engine.respond(c, claim.getId(), second.getId(), ResponseType.PART_ADMISSION, new BigDecimal("8000.00"),
            ISSUED.plusDays(12));
        engine.decide(c, claim.getId(), second.getId(), ClaimantDecision.ACCEPT_ADMISSION, ISSUED.plusDays(13));

        assertThat(state(c, claim, first)).isEqualTo(PROCEEDING);
        assertThat(state(c, claim, second)).isEqualTo(ENDED);
        assertThat(c.judgments()).singleElement()
            .satisfies(judgment -> assertThat(judgment.getAmount()).isEqualByComparingTo("8000.00"));
        assertThat(claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        assertThat(c.caseRecord().isOffline()).isFalse();
        assertThat(CaseStateDeriver.derive(c, null)).isEqualTo(CaseState.JUDICIAL_REFERRAL);
    }

    @Test
    void oneVTwoCaseManagementStartsWhenTheSilentDefendantsTimeHasExpired() {
        ParticipationBuilder b = ParticipationBuilder.forCase(3L, ISSUED);
        PartyEntity claimant = b.individual("Ann", "Claimant");
        PartyEntity first = b.individual("Dan", "First");
        PartyEntity second = b.individual("Eve", "Second");
        ClaimEntity claim = b.claim(UNSPECIFIED, null, "1v2");
        b.claimant(claim, claimant);
        b.defendant(claim, first);
        b.defendant(claim, second);
        CaseParticipation c = b.build();

        engine.respond(c, claim.getId(), first.getId(), ResponseType.FULL_DEFENCE, null, ISSUED.plusDays(5));
        engine.decide(c, claim.getId(), first.getId(), ClaimantDecision.PROCEED, ISSUED.plusDays(20));

        // CPR 26.4(3): all defended, or the last defence period has expired, whichever is sooner
        assertThat(claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        assertThat(state(c, claim, second)).isEqualTo(AWAITING_RESPONSE);
        engine.requestDefaultJudgment(c, claim.getId(), second.getId(), ISSUED.plusDays(21));
        assertThat(state(c, claim, second)).isEqualTo(PROCEEDING);
    }

    @Test
    void twoVOneClaimantsDecideDifferentlyOnWhetherToProceed() {
        ParticipationBuilder b = ParticipationBuilder.forCase(4L, ISSUED);
        PartyEntity first = b.individual("Ann", "First");
        PartyEntity second = b.company("Second Claimant Ltd");
        PartyEntity defendant = b.company("Defendant Ltd");
        ClaimEntity claim = b.claim(SPECIFIED, "12000.00", "2v1");
        b.claimant(claim, first);
        b.claimant(claim, second);
        b.defendant(claim, defendant);
        CaseParticipation c = b.build();

        engine.respond(c, claim.getId(), defendant.getId(), ResponseType.FULL_DEFENCE, null, ISSUED.plusDays(5));

        // the second claimant may not discontinue without the first's consent or the court's permission
        assertThatThrownBy(() -> engine.end(c, claim.getId(), second.getId(), Outcome.DISCONTINUED, false,
            ISSUED.plusDays(8)))
            .isInstanceOf(TransitionRefused.class)
            .hasMessageContaining("consent");
        engine.end(c, claim.getId(), second.getId(), Outcome.NOT_PURSUED, false, ISSUED.plusDays(8));
        engine.decide(c, claim.getId(), defendant.getId(), ClaimantDecision.PROCEED, ISSUED.plusDays(9));

        assertThat(state(c, claim, second)).isEqualTo(ENDED);
        assertThat(state(c, claim, first)).isEqualTo(ACTIVE);
        assertThat(state(c, claim, defendant)).isEqualTo(PROCEEDING);
        assertThat(claim.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
    }

    @Test
    void homeownerArchitectBuilderBrickSupplierChain() {
        ParticipationBuilder b = ParticipationBuilder.forCase(5L, ISSUED);
        PartyEntity homeowner = b.individual("Priya", "Shah");
        PartyEntity architect = b.company("Ashby Design");
        final PartyEntity builder = b.company("Kerr Build");
        final PartyEntity supplier = b.company("Northern Brick");
        ClaimEntity main = b.claim(UNSPECIFIED, null, "Failed extension");
        b.claimant(main, homeowner);
        b.addPosition(main, architect, uk.gov.hmcts.reform.civil.multiparty.model.Capacity.DEFENDANT, NOT_SERVED)
            .setDeadline(ISSUED.plusMonths(4));
        CaseParticipation c = b.build();
        LocalDateTime t = ISSUED;

        engine.serveClaimForm(c, main.getId(), architect.getId(), true, t = t.plusDays(1));
        // the architect brings in the builder with the defence: no permission needed (CPR 20.7(3)(a))
        ClaimEntity architectVBuilder = engine.bringPart20Claim(c, main.getId(), architect.getId(), List.of(builder),
            false, UNSPECIFIED, null, "Contribution", false, t = t.plusDays(10));
        engine.respond(c, main.getId(), architect.getId(), ResponseType.FULL_DEFENCE, null, t);

        // the builder brings in the brick supplier with its own defence
        ClaimEntity builderVSupplier = engine.bringPart20Claim(c, architectVBuilder.getId(), builder.getId(),
            List.of(supplier), false, UNSPECIFIED, null, "Contribution", false, t = t.plusDays(10));
        engine.respond(c, architectVBuilder.getId(), builder.getId(), ResponseType.FULL_DEFENCE, null, t);

        // the supplier denies it and counterclaims against the builder for an unpaid invoice
        ClaimEntity counterclaim = engine.bringPart20Claim(c, builderVSupplier.getId(), supplier.getId(),
            List.of(builder), true, SPECIFIED, "18450.00", "Unpaid invoice", false, t = t.plusDays(10));
        engine.respond(c, builderVSupplier.getId(), supplier.getId(), ResponseType.FULL_DEFENCE, null, t);

        assertThat(c.claims()).extracting(ClaimEntity::getClaimNumber).containsExactly(1, 2, 3, 4);
        assertThat(counterclaim.getArisesFromClaimId()).isEqualTo(builderVSupplier.getId());
        // the builder is a defendant on claims 2 and 4 and the claimant on claim 3
        assertThat(c.positionsOf(builder.getId()))
            .extracting(position -> c.claim(position.getClaimId()).getClaimNumber() + ":" + position.getCapacity())
            .containsExactlyInAnyOrder("2:DEFENDANT", "3:CLAIMANT", "4:DEFENDANT");

        // no acknowledgment of service on a counterclaim (CPR 20.4(3))
        LocalDateTime soon = t.plusDays(1);
        assertThatThrownBy(() -> engine.acknowledge(c, counterclaim.getId(), builder.getId(), soon))
            .isInstanceOf(TransitionRefused.class);
        // Part 12 applies to the counterclaim but not to the other additional claims (CPR 20.3(3))
        LocalDateTime late = t.plusDays(60);
        assertThat(engine.availableTo(c, c.position(counterclaim.getId(), builder.getId()).orElseThrow(), late))
            .contains(DefendantMachine.Trigger.REQUEST_DEFAULT_JUDGMENT);

        engine.decide(c, main.getId(), architect.getId(), ClaimantDecision.PROCEED, t = t.plusDays(5));
        assertThat(main.getState()).isEqualTo(ClaimState.CASE_MANAGEMENT);
        // Part 20 claims still being pleaded do not pull the case back from case management
        assertThat(CaseStateDeriver.derive(c, null)).isEqualTo(CaseState.JUDICIAL_REFERRAL);

        engine.decide(c, architectVBuilder.getId(), builder.getId(), ClaimantDecision.PROCEED, t);
        engine.decide(c, builderVSupplier.getId(), supplier.getId(), ClaimantDecision.PROCEED, t);
        engine.respond(c, counterclaim.getId(), builder.getId(), ResponseType.PART_ADMISSION,
            new BigDecimal("6000.00"), t = t.plusDays(3));
        engine.decide(c, counterclaim.getId(), builder.getId(), ClaimantDecision.REJECT_ADMISSION, t.plusDays(1));

        assertThat(c.claims()).extracting(ClaimEntity::getState).containsOnly(ClaimState.CASE_MANAGEMENT);
    }

    @Test
    void stayedClaimOnlySettlesOrDiscontinuesUntilTheStayIsLifted() {
        OneVOne x = new OneVOne(SPECIFIED, "500.00");
        engine.serveClaimForm(x.cp, x.claim.getId(), x.defendant.getId(), true, ISSUED.plusDays(1));
        engine.stay(x.cp, x.claim.getId());
        assertThat(CaseStateDeriver.derive(x.cp, null)).isEqualTo(CaseState.CASE_STAYED);
        assertThatThrownBy(() -> engine.respond(x.cp, x.claim.getId(), x.defendant.getId(), ResponseType.FULL_DEFENCE,
            null, ISSUED.plusDays(3))).isInstanceOf(TransitionRefused.class);
        engine.liftStay(x.cp, x.claim.getId(), ISSUED.plusDays(4));
        engine.end(x.cp, x.claim.getId(), x.defendant.getId(), Outcome.SETTLED, false, ISSUED.plusDays(5));
        assertThat(CaseStateDeriver.derive(x.cp, null)).isEqualTo(CaseState.CASE_SETTLED);
    }

    @Test
    void offlineCaseRefusesEverything() {
        OneVOne x = new OneVOne(SPECIFIED, "500.00");
        engine.takeOffline(x.cp, "Transferred to county court hearing centre");
        assertThat(CaseStateDeriver.derive(x.cp, null)).isEqualTo(CaseState.PROCEEDS_IN_HERITAGE_SYSTEM);
        UUID claimId = x.claim.getId();
        UUID defendantId = x.defendant.getId();
        assertThatThrownBy(() -> engine.serveClaimForm(x.cp, claimId, defendantId, true, ISSUED.plusDays(1)))
            .isInstanceOf(TransitionRefused.class)
            .hasMessageContaining("offline");
    }

    private static PositionState state(CaseParticipation c, ClaimEntity claim, PartyEntity party) {
        return c.position(claim.getId(), party.getId()).orElseThrow().getState();
    }
}
