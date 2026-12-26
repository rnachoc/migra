package io.github.rnachoc.migra.shadow;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides from the traffic whether the new version may take the place of the old one. Nothing here changes the traffic:
 * a person does that, with this decision at hand.
 *
 * @param minCompared         compared requests that are enough to say something
 * @param minUsedPercent      operations that the traffic has to use
 * @param maxUncertainPercent compared requests whose difference may come from the order of the writes
 * @author Ignacio Rodriguez Caro
 */
record PromotionPolicy(long minCompared, long minUsedPercent, long maxUncertainPercent) {

    /** The thresholds of Migra. They are a choice and not a measurement (ADR 0019). */
    static final PromotionPolicy DEFAULT = new PromotionPolicy(1000, 80, 1);

    /** What to do with the new version. */
    enum Verdict {
        /** It answers like the old one. */
        PROMOTE,
        /** There is not enough to decide. */
        WAIT,
        /** It answers in another way. */
        REJECT
    }

    /**
     * A decision.
     *
     * @param reasons why it is not {@link Verdict#PROMOTE}
     */
    record Decision(Verdict verdict, List<String> reasons) {
    }

    /** Decides. One different answer is enough to reject, no matter how much traffic there was. */
    Decision decide(Traffic traffic) {
        if (traffic.different() > 0) {
            return new Decision(Verdict.REJECT, List.of(traffic.different() + " requests got another answer"));
        }
        List<String> reasons = new ArrayList<>();
        if (traffic.outOfSync()) {
            reasons.add("the new version missed a write or the comparison failed, so it has to start again with a copy of the data");
        }
        if (traffic.pending() > 0) {
            reasons.add(traffic.pending() + " requests wait for the new version");
        }
        if (traffic.compared() < minCompared) {
            reasons.add(traffic.compared() + " requests compared, and it needs " + minCompared);
        }
        if (traffic.usedPercent() < minUsedPercent) {
            reasons.add(traffic.usedPercent() + "% of the operations used, and it needs " + minUsedPercent + "%");
        }
        if (traffic.uncertain() * 100 > traffic.compared() * maxUncertainPercent) {
            reasons.add(traffic.uncertain() + " different answers during a write, more than " + maxUncertainPercent + "%");
        }
        if (traffic.unpublished() > 0) {
            reasons.add(traffic.unpublished() + " divergences did not reach Kafka");
        }
        return new Decision(reasons.isEmpty() ? Verdict.PROMOTE : Verdict.WAIT, List.copyOf(reasons));
    }
}
