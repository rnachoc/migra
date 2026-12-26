package io.github.rnachoc.migra.core.run;

import java.util.List;
import java.util.Map;

/**
 * What is behind the numbers of one attempt, for a person who looks at it in the console. {@code core/evidence/evidence.py}
 * collects it. The gate never reads it.
 *
 * @param recipes         names of the recipes that ran
 * @param files           files that they changed
 * @param answers         recorded requests that got another answer
 * @param testsFailed     characterization tests that failed
 * @param testsLost       characterization tests that no longer compile
 * @param advisoriesAdded known vulnerabilities that are new
 * @param advisoriesFixed known vulnerabilities that are gone
 * @param agent           events of the agent, with names, counts and times
 * @param diagnosis       what the agent said at the end
 * @author Ignacio Rodriguez Caro
 */
public record Evidence(List<String> recipes, List<String> files, List<ChangedAnswer> answers,
        List<String> testsFailed, List<String> testsLost, List<String> advisoriesAdded, List<String> advisoriesFixed,
        List<Map<String, Object>> agent, List<String> diagnosis) {

    /**
     * A recorded request with another answer.
     *
     * @param request     method and path
     * @param differences the parts that are not the same
     */
    public record ChangedAnswer(String request, List<Difference> differences) {
    }

    /**
     * One part of an answer.
     *
     * @param where  its place in the answer
     * @param before what the legacy application says, or null if it has no such part
     * @param after  what the new code says, or null
     */
    public record Difference(String where, String before, String after) {
    }
}
