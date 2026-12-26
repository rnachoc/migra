package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds the ways a patch could make the tests pass without making the code right (PLAN principle 4).
 *
 * <p>It compares what the files say before and after the whole patch, never the lines of the diff. It is strict on
 * purpose: an honest change that looks like a cheat is refused with a hint, and the agent can write it in another way.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class CheatDetector {

    private static final Pattern OTHER_TEST_LANGUAGE = Pattern.compile(".*\\.(?:kt|kts|groovy|scala|feature)");

    private final JavaRules javaRules = new JavaRules();
    private final PomRules pomRules = new PomRules();

    /**
     * @param changes every file of the patch
     * @param workspace the project before the patch. It is only read when the changes need it.
     * @throws Refusal if a file cannot be read well enough to check it
     */
    public List<CheatFinding> inspect(List<FileChange> changes, ProjectFiles workspace) {
        List<CheatFinding> findings = new ArrayList<>();
        for (FileChange change : changes) {
            if (JavaRules.isTestSource(change.path()) && OTHER_TEST_LANGUAGE.matcher(change.path()).matches()) {
                throw new Refusal("tests in this language cannot be checked: " + change.path(),
                        "Leave this file as it is. A person has to migrate it.");
            }
            if (TestResources.isTestData(change)) {
                findings.add(new CheatFinding(CheatType.ASSERTION_WEAKENED, change.path(), "test data", "test data changes"));
            }
        }
        try {
            findings.addAll(javaRules.inspect(changes.stream().filter(FileChange::isJava).toList(), workspace));
            findings.addAll(pomRules.inspect(changes.stream().filter(FileChange::isPom).toList(), workspace));
        } catch (StackOverflowError e) {
            // The parsers and the rules follow the nesting of the code.
            throw new Refusal("a file is nested too deeply to check it", "Split the long expression or the nested blocks.");
        }
        return List.copyOf(findings);
    }
}
