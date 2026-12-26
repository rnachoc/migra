package io.github.rnachoc.migra.verifier.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Tests which answers can be compared later, and when the whole recording is refused.
 *
 * @author Ignacio Rodriguez Caro
 */
class StabilityTest {

    private final AnswerComparator comparator = new AnswerComparator(new Rules(Set.of(), List.of()));

    /** Makes a run of 20 requests, in which the first ones get another text and the next ones no answer. */
    private static List<Exchange> run(int different, int lost) {
        return IntStream.range(0, 20).mapToObj(i -> {
            boolean none = i >= different && i < different + lost;
            return new Exchange(new Request("r" + i, "GET", "/" + i, null, null, null, null, "test"),
                    new Answer(none ? 0 : 200, new TreeMap<>(),
                            Body.of((none ? "" : i < different ? "other" : "same").getBytes()), none ? "Lost" : null), null);
        }).toList();
    }

    /** Returns the reasons in a baseline. */
    private List<String> reasons(List<Exchange> recording, List<Exchange> replay) {
        return Stability.check(recording, List.of(recording, replay), comparator).stream().map(Exchange::unstable)
                .filter(Objects::nonNull).toList();
    }

    /** Keeps a few unstable requests with the reason. */
    @Test
    void marksWhatIsNotTheSame() {
        assertEquals(List.of("replay 2 is different: body line 1", "replay 2 is different: body line 1"),
                reasons(run(0, 0), run(2, 0)));
        assertEquals(List.of("no answer: Lost"), reasons(run(0, 1), run(0, 1)));
    }

    /** Refuses a replay that lost answers, which would leave requests out of every later comparison. */
    @Test
    void refusesAReplayThatStopped() {
        VerifierException error = assertThrows(VerifierException.class, () -> reasons(run(0, 0), run(0, 1)));

        assertTrue(error.getMessage().contains("r0"), error.getMessage());
    }

    /** Refuses a recording when many answers change, for example because the database went away. */
    @Test
    void refusesTooManyUnstableRequests() {
        VerifierException error = assertThrows(VerifierException.class, () -> reasons(run(0, 0), run(3, 0)));

        assertTrue(error.getMessage().startsWith("3 of 20"), error.getMessage());
    }

    /** Refuses a comparison in which nothing can be compared. */
    @Test
    void refusesABaselineWithoutStableRequests() {
        List<Exchange> unstable = run(0, 0).stream()
                .map(exchange -> new Exchange(exchange.request(), exchange.answer(), "why")).toList();

        assertThrows(VerifierException.class, () -> ReplayReport.of(unstable, run(0, 0), new Rules(Set.of(), List.of())));
    }
}
