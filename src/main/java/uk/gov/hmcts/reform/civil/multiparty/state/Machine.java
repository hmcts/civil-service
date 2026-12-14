package uk.gov.hmcts.reform.civil.multiparty.state;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * A small state machine defined as a table of guarded transitions. The table is the single source for behaviour, for
 * the state and transition counts, and for the Mermaid diagrams committed beside the code.
 *
 * @param <S> the states
 * @param <T> the triggers (actions or system events)
 * @param <C> what the guards read
 */
public final class Machine<S extends Enum<S>, T extends Enum<T>, C> {

    private final String name;
    private final Set<S> states;
    private final List<Transition<S, T, C>> transitions;

    private Machine(String name, Set<S> states, List<Transition<S, T, C>> transitions) {
        this.name = name;
        this.states = Collections.unmodifiableSet(states);
        this.transitions = List.copyOf(transitions);
    }

    public static <S extends Enum<S>, T extends Enum<T>, C> Builder<S, T, C> builder(String name, Set<S> states) {
        return new Builder<>(name, states);
    }

    public String name() {
        return name;
    }

    public Set<S> states() {
        return states;
    }

    public List<Transition<S, T, C>> transitions() {
        return transitions;
    }

    /** Each (from, to) edge counts once, so a transition allowed from three states counts three times. */
    public int edgeCount() {
        return transitions.stream().mapToInt(transition -> transition.from().size()).sum();
    }

    /** The first transition for this trigger from this state whose guard passes. */
    public Optional<Transition<S, T, C>> find(S current, T trigger, C context) {
        return transitions.stream()
            .filter(transition -> transition.trigger() == trigger && transition.from().contains(current))
            .filter(transition -> transition.guard().test(context))
            .findFirst();
    }

    /** Moves to the next state, or explains why the trigger is not allowed. */
    public S fire(S current, T trigger, C context) {
        return find(current, trigger, context)
            .map(Transition::to)
            .orElseThrow(() -> new TransitionRefused(refusal(current, trigger)));
    }

    /** The triggers that would succeed from this state. */
    public Set<T> available(S current, C context) {
        return transitions.stream()
            .filter(transition -> transition.from().contains(current) && transition.guard().test(context))
            .map(Transition::trigger)
            .collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    private String refusal(S current, T trigger) {
        List<String> guards = transitions.stream()
            .filter(transition -> transition.trigger() == trigger && transition.from().contains(current))
            .map(Transition::guardText)
            .toList();
        return guards.isEmpty()
            ? name + ": " + trigger + " is not possible from " + current
            : name + ": " + trigger + " from " + current + " needs " + String.join(" or ", guards);
    }

    /** A Mermaid state diagram generated from the table. */
    public String toMermaid() {
        StringBuilder out = new StringBuilder("stateDiagram-v2\n");
        S first = states.iterator().next();
        out.append("    [*] --> ").append(first.name()).append('\n');
        for (Transition<S, T, C> transition : transitions) {
            for (S from : transition.from()) {
                out.append("    ").append(from.name()).append(" --> ").append(transition.to().name())
                    .append(" : ").append(transition.trigger().name());
                if (!transition.guardText().isEmpty()) {
                    out.append(" [").append(transition.guardText()).append(']');
                }
                out.append('\n');
            }
        }
        states.stream()
            .filter(state -> transitions.stream().noneMatch(transition -> transition.from().contains(state)))
            .forEach(terminal -> out.append("    ").append(terminal.name()).append(" --> [*]\n"));
        return out.toString();
    }

    /**
     * One row of the table.
     *
     * @param guardText a short description of the guard, shown in diagrams and refusals
     * @param rule      where the rule comes from (a CPR rule or a code location)
     */
    public record Transition<S extends Enum<S>, T extends Enum<T>, C>(
        T trigger, Set<S> from, S to, Predicate<C> guard, String guardText, String rule) {
    }

    /** Builds the table. */
    public static final class Builder<S extends Enum<S>, T extends Enum<T>, C> {

        private final String name;
        private final Set<S> states;
        private final List<Transition<S, T, C>> transitions = new ArrayList<>();

        private Builder(String name, Set<S> states) {
            this.name = name;
            this.states = states;
        }

        public Builder<S, T, C> on(T trigger, Set<S> from, S to, String rule) {
            return on(trigger, from, to, context -> true, "", rule);
        }

        public Builder<S, T, C> on(T trigger, Set<S> from, S to, Predicate<C> guard, String guardText, String rule) {
            if (!states.containsAll(from) || !states.contains(to)) {
                throw new IllegalArgumentException(name + ": " + trigger + " uses a state outside the machine");
            }
            transitions.add(new Transition<>(trigger, from, to, guard, guardText, rule));
            return this;
        }

        public Builder<S, T, C> on(T trigger, S from, S to, Predicate<C> guard, String guardText, String rule) {
            return on(trigger, EnumSet.of(from), to, guard, guardText, rule);
        }

        public Builder<S, T, C> on(T trigger, S from, S to, String rule) {
            return on(trigger, EnumSet.of(from), to, rule);
        }

        public Machine<S, T, C> build() {
            return new Machine<>(name, states, transitions);
        }
    }
}
