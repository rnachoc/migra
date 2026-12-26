package io.github.rnachoc.migra.rewrite.report;

import com.fasterxml.jackson.annotation.JsonValue;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import io.github.rnachoc.migra.rewrite.finding.SeenBy;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How risky a module is, by one rule: what the compiler does not notice is worse than what it does.
 *
 * @param findings number of findings of each kind in the code that is not a test. For packages, number of files.
 * @author Ignacio Rodriguez Caro
 */
public record Risk(Level level, Map<FindingKind, Long> findings) {

    /**
     * The level of a module.
     *
     * @author Ignacio Rodriguez Caro
     */
    public enum Level {
        /** Nothing found. */
        LOW,
        /** The build stops until somebody handles every finding. */
        MEDIUM,
        /** Something can change without any error in the build. */
        HIGH;

        /** Returns the name in the reports. */
        @JsonValue
        public String label() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Works out the risk of one module. Test code does not count: a broken test shows itself. */
    static Risk of(String module, List<Finding> findings, List<PackageUse> packages) {
        Map<FindingKind, Long> counts = new EnumMap<>(FindingKind.class);
        findings.stream().filter(finding -> finding.module().equals(module) && !finding.test())
                .forEach(finding -> counts.merge(finding.kind(), 1L, Long::sum));
        for (FindingKind kind : List.of(FindingKind.MOVED_PACKAGE, FindingKind.MAJOR_UPGRADE)) {
            long files = packages.stream()
                    .filter(use -> use.kind() == kind && use.module().equals(module) && !use.test())
                    .flatMap(use -> use.files().stream()).distinct().count();
            if (files > 0) {
                counts.put(kind, files);
            }
        }
        Level level = counts.keySet().stream()
                .map(kind -> kind.seenBy() == SeenBy.TESTS ? Level.HIGH : Level.MEDIUM)
                .max(Level::compareTo).orElse(Level.LOW);
        return new Risk(level, counts);
    }
}
