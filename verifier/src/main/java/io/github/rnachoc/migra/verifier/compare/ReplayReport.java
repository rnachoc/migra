package io.github.rnachoc.migra.verifier.compare;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What a new version answers in another way than the legacy application.
 *
 * @param requests     requests of the baseline
 * @param compared     those that were compared
 * @param different    those with a difference
 * @param differences  the requests with their differences, in the order of the scenario
 * @param excluded     the requests that were not compared
 * @param rules        how many answers of both versions each normalization rule changed
 * @param otherHeaders changes in headers that do not count as a difference
 * @author Ignacio Rodriguez Caro
 */
public record ReplayReport(int requests, int compared, int different, List<ChangedAnswer> differences,
                           List<Excluded> excluded, Map<String, Integer> rules, List<HeaderChange> otherHeaders) {

    /**
     * A request that got another answer.
     *
     * @author Ignacio Rodriguez Caro
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ChangedAnswer(String id, String method, String path, String user, String why,
                                List<Difference> differences) {
    }

    /**
     * A request that was sent and not compared, with the reason.
     *
     * @author Ignacio Rodriguez Caro
     */
    public record Excluded(String id, String method, String path, String reason) {
    }

    /**
     * A header that changed in the same way in some answers.
     *
     * @author Ignacio Rodriguez Caro
     */
    public record HeaderChange(String name, String expected, String actual, int answers) {
    }

    /** Compares the answers of a new version with a baseline. */
    public static ReplayReport of(List<Exchange> baseline, List<Exchange> replay, Rules rules) {
        Stability.requireSameRequests(baseline, replay);
        AnswerComparator comparator = new AnswerComparator(rules);
        List<ChangedAnswer> changed = new ArrayList<>();
        List<Excluded> excluded = new ArrayList<>();
        Map<HeaderChange, Integer> headers = new HashMap<>();
        for (int i = 0; i < baseline.size(); i++) {
            Exchange expected = baseline.get(i);
            Request request = expected.request();
            if (expected.unstable() != null) {
                excluded.add(new Excluded(request.id(), request.method(), request.path(), expected.unstable()));
                continue;
            }
            Exchange actual = replay.get(i);
            List<Difference> differences = comparator.compare(request, expected.answer(), actual.answer());
            if (!differences.isEmpty()) {
                changed.add(new ChangedAnswer(request.id(), request.method(), request.path(), request.user(),
                        request.why(), differences));
            }
            countHeaders(expected, actual, rules.headers(), headers);
        }
        int compared = baseline.size() - excluded.size();
        if (compared == 0) {
            throw new VerifierException("the baseline has no stable request to compare");
        }
        return new ReplayReport(baseline.size(), compared, changed.size(), changed, excluded,
                new TreeMap<>(comparator.uses()), headers.entrySet().stream()
                        .map(entry -> new HeaderChange(entry.getKey().name(), entry.getKey().expected(),
                                entry.getKey().actual(), entry.getValue()))
                        .sorted(Comparator.comparing(HeaderChange::name).thenComparing(HeaderChange::expected)
                                .thenComparing(HeaderChange::actual)).toList());
    }

    /** Counts the changes in the headers that are not compared. */
    private static void countHeaders(Exchange expected, Exchange actual, Set<String> compared,
                                     Map<HeaderChange, Integer> changes) {
        Set<String> names = new TreeSet<>(expected.answer().headers().keySet());
        names.addAll(actual.answer().headers().keySet());
        names.removeAll(compared);
        for (String name : names) {
            String before = String.join(", ", expected.answer().headers().getOrDefault(name, List.of()));
            String after = String.join(", ", actual.answer().headers().getOrDefault(name, List.of()));
            if (!before.equals(after)) {
                changes.merge(new HeaderChange(name, before, after, 0), 1, Integer::sum);
            }
        }
    }
}
