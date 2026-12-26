package io.github.rnachoc.migra.shadow;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rnachoc.migra.shadow.PromotionPolicy.Decision;
import io.github.rnachoc.migra.shadow.PromotionPolicy.Verdict;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Tests each threshold at its limit.
 *
 * @author Ignacio Rodriguez Caro
 */
class PromotionPolicyTest {

    private static final PromotionPolicy POLICY = new PromotionPolicy(100, 50, 1);

    /** Creates traffic of an application with two operations. */
    private static Traffic traffic(long compared, long different, long uncertain, boolean outOfSync, long pending,
                                   long unpublished, Map<String, Long> used) {
        return new Traffic(compared, compared, different, uncertain, 0, outOfSync, pending, unpublished,
                List.of("GET /a", "GET /b"), used, Map.of());
    }

    /** Checks that one reason is enough to wait. */
    private static void waitsFor(String reason, Traffic traffic) {
        Decision decision = POLICY.decide(traffic);
        assertEquals(Verdict.WAIT, decision.verdict());
        assertEquals(1, decision.reasons().size());
        assertEquals(true, decision.reasons().getFirst().contains(reason), decision.reasons().getFirst());
    }

    /** Traffic that just reaches every threshold is enough. */
    @Test
    void promotesAtTheLimits() {
        assertEquals(new Decision(Verdict.PROMOTE, List.of()),
                POLICY.decide(traffic(100, 0, 1, false, 0, 0, Map.of("GET /a", 100L))));
    }

    /** One different answer is enough, also when there is little traffic. */
    @Test
    void rejectsOneDifference() {
        assertEquals(Verdict.REJECT, POLICY.decide(traffic(3, 1, 0, true, 0, 0, Map.of())).verdict());
    }

    /** Each thing that is missing is a reason to wait. */
    @Test
    void waitsForEvidence() {
        Map<String, Long> used = Map.of("GET /a", 1L);
        waitsFor("99 requests compared", traffic(99, 0, 0, false, 0, 0, used));
        waitsFor("0% of the operations", traffic(100, 0, 0, false, 0, 0, Map.of("other", 100L)));
        waitsFor("2 different answers during a write", traffic(100, 0, 2, false, 0, 0, used));
        waitsFor("missed a write", traffic(100, 0, 0, true, 0, 0, used));
        waitsFor("1 requests wait", traffic(100, 0, 0, false, 1, 0, used));
        waitsFor("1 divergences did not reach Kafka", traffic(100, 0, 0, false, 0, 1, used));
    }
}
