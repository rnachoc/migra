package io.github.rnachoc.migra.verifier.compare;

import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds which answers of the legacy application are always the same. Only those can say something about a new version.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Stability {

    /** With more unstable requests than this, something is wrong with the runs and not with some answers. */
    private static final double MAX_UNSTABLE = 0.1;

    /** Not meant to be created. */
    private Stability() {
    }

    /**
     * Compares a recording with its replays against the same application. It fails when a replay lost an answer or when
     * too many answers are not the same, because then the application stopped or never worked as in the recording.
     *
     * @return the recording, with a reason in each exchange that was not always the same
     */
    public static List<Exchange> check(List<Exchange> recording, List<List<Exchange>> replays, AnswerComparator comparator) {
        replays.forEach(replay -> {
            requireSameRequests(recording, replay);
            requireAnswers(recording, replay);
        });
        List<Exchange> checked = new ArrayList<>();
        for (int i = 0; i < recording.size(); i++) {
            Exchange recorded = recording.get(i);
            String reason = recorded.answer().status() == 0 ? "no answer: " + recorded.answer().error() : null;
            for (int run = 0; run < replays.size() && reason == null; run++) {
                List<Difference> differences =
                        comparator.compare(recorded.request(), recorded.answer(), replays.get(run).get(i).answer());
                if (!differences.isEmpty()) {
                    reason = "replay " + (run + 1) + " is different: " + differences.getFirst().where()
                            + (differences.size() > 1 ? " and other parts" : "");
                }
            }
            checked.add(new Exchange(recorded.request(), recorded.answer(), reason));
        }
        long unstable = checked.stream().filter(exchange -> exchange.unstable() != null).count();
        if (unstable > recording.size() * MAX_UNSTABLE) {
            throw new VerifierException(unstable + " of " + recording.size() + " requests are not repeatable, the first is "
                    + checked.stream().filter(exchange -> exchange.unstable() != null).findFirst()
                            .map(exchange -> exchange.request().id() + " (" + exchange.unstable() + ")").orElseThrow());
        }
        return List.copyOf(checked);
    }

    /** Fails if a replay has no answer where the recording has one. */
    private static void requireAnswers(List<Exchange> recording, List<Exchange> replay) {
        for (int i = 0; i < recording.size(); i++) {
            if (recording.get(i).answer().status() != 0 && replay.get(i).answer().status() == 0) {
                throw new VerifierException("a replay of the legacy application got no answer to the request "
                        + recording.get(i).request().id());
            }
        }
    }

    /** Fails if a replay did not send exactly the recorded requests. */
    static void requireSameRequests(List<Exchange> recording, List<Exchange> replay) {
        if (!recording.stream().map(Exchange::request).toList().equals(replay.stream().map(Exchange::request).toList())) {
            throw new VerifierException("the replay did not send the requests of the recording");
        }
    }
}
