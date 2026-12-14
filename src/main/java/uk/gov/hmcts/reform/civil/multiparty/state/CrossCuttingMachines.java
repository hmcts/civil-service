package uk.gov.hmcts.reform.civil.multiparty.state;

import uk.gov.hmcts.reform.civil.multiparty.model.BreathingSpace;
import uk.gov.hmcts.reform.civil.multiparty.model.Online;
import uk.gov.hmcts.reform.civil.multiparty.model.Stay;

import java.util.EnumSet;

/**
 * Concerns that can apply at almost any step of the journey. Each is modelled once, beside the journey machines,
 * instead of as extra copies of every journey state ("stayed while awaiting response", "stayed while proceeding"...).
 * {@link ClaimEngine} applies their effect as a guard on every journey transition.
 */
public final class CrossCuttingMachines {

    /** Stay of a claim: the whole claim pauses at the step it is at, and resumes there. */
    public enum StayTrigger {
        STAY,
        LIFT_STAY
    }

    /** Debt respite for a party, across every claim on which they are a debtor. */
    public enum BreathingSpaceTrigger {
        ENTER_BREATHING_SPACE,
        LIFT_BREATHING_SPACE
    }

    /** Handing the whole case to Caseman. */
    public enum OnlineTrigger {
        TAKE_OFFLINE
    }

    public static final Machine<Stay, StayTrigger, Void> STAY =
        Machine.<Stay, StayTrigger, Void>builder("Claim stay", EnumSet.allOf(Stay.class))
            .on(StayTrigger.STAY, Stay.NONE, Stay.STAYED, "CPR 3.1(2)(g), 15.10(3), 15.11(1), 26.5")
            .on(StayTrigger.LIFT_STAY, Stay.STAYED, Stay.NONE, "CPR 15.10(4), 15.11(2), 26.5(5)-(6)")
            .build();

    public static final Machine<BreathingSpace, BreathingSpaceTrigger, Void> BREATHING_SPACE =
        Machine.<BreathingSpace, BreathingSpaceTrigger, Void>builder("Breathing space",
                EnumSet.allOf(BreathingSpace.class))
            .on(BreathingSpaceTrigger.ENTER_BREATHING_SPACE, BreathingSpace.NONE, BreathingSpace.IN_BREATHING_SPACE,
                "Debt Respite Scheme (Breathing Space Moratorium) Regulations 2020")
            .on(BreathingSpaceTrigger.LIFT_BREATHING_SPACE, BreathingSpace.IN_BREATHING_SPACE, BreathingSpace.NONE,
                "Debt Respite Scheme (Breathing Space Moratorium) Regulations 2020")
            .build();

    public static final Machine<Online, OnlineTrigger, Void> ONLINE =
        Machine.<Online, OnlineTrigger, Void>builder("Case online", EnumSet.allOf(Online.class))
            .on(OnlineTrigger.TAKE_OFFLINE, Online.ONLINE, Online.OFFLINE, "Caseman pathway, unchanged")
            .build();

    private CrossCuttingMachines() {
    }
}
