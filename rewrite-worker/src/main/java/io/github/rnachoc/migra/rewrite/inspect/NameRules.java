package io.github.rnachoc.migra.rewrite.inspect;

import io.github.rnachoc.migra.rewrite.finding.MovingPackages;
import io.github.rnachoc.migra.rewrite.jdk.JdkReleases;
import io.github.rnachoc.migra.rewrite.plan.Step;
import io.github.rnachoc.migra.rewrite.project.AppModule;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Decides which step breaks a name that stands in a text, where neither the compiler nor a rename of imports sees it.
 *
 * @author Ignacio Rodriguez Caro
 */
final class NameRules {

    /** Not meant to be created. */
    private NameRules() {
    }

    /** Returns the step that renames, replaces or removes what the name stands for, if there is one. */
    static Optional<Step> stepOf(String name, AppModule module, boolean test, LibraryIndex libraries,
                                 JdkReleases jdk) {
        Optional<Step> moved = MovingPackages.stepThatMoves(name);
        if (moved.isPresent()) {
            return moved;
        }
        OptionalInt removed = jdk.classRemovedIn(name);
        return removed.isPresent() && !libraries.provides(module, test, name)
                ? Optional.of(Step.forJava(removed.getAsInt())) : Optional.empty();
    }
}
