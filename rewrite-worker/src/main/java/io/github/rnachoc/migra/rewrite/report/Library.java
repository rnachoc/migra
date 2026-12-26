package io.github.rnachoc.migra.rewrite.report;

import io.github.rnachoc.migra.rewrite.project.Coordinates;
import java.util.List;

/**
 * One library in the dependency trees of the application.
 *
 * @param scope          the widest scope it has in any module
 * @param usedIn         modules that see it
 * @param declaredIn     modules that name it in their own POM
 * @param broughtBy      libraries that depend on it. Following them upwards gives the tree again.
 * @param javaEePackages {@code javax} packages that its own classes use and that move to {@code jakarta}. A library with
 *                       any of them needs another version when the application moves.
 * @param advisories     ids of the known vulnerabilities of this version
 * @author Ignacio Rodriguez Caro
 */
public record Library(Coordinates artifact, String scope, List<String> usedIn, List<String> declaredIn,
                      List<String> broughtBy, List<String> javaEePackages, List<String> advisories) {
}
