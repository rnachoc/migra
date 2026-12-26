package io.github.rnachoc.migra.rewrite.finding;

import io.github.rnachoc.migra.rewrite.plan.Step;
import java.util.List;

/**
 * The files of a module that use a package which a step renames, replaces or upgrades to another major version.
 *
 * @param kind        {@link FindingKind#MOVED_PACKAGE} or {@link FindingKind#MAJOR_UPGRADE}
 * @param packageName the package, without its subpackages when they move as one, for example {@code javax.persistence}
 * @param step        the step that does it
 * @author Ignacio Rodriguez Caro
 */
public record PackageUse(String packageName, FindingKind kind, Step step, String module, boolean test, List<String> files) {
}
