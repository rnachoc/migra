package io.github.rnachoc.migra.rewrite.project;

/**
 * One place of an artifact in the dependency tree of a module. The parent is the artifact that brings it, or
 * {@code null} when the module itself declares it.
 *
 * @author Ignacio Rodriguez Caro
 */
public record Dependency(Coordinates coordinates, String scope, Coordinates parent) {

    /** Says whether the module declares this artifact in its own POM. */
    public boolean direct() {
        return parent == null;
    }

    /** Says whether only tests see this artifact. */
    public boolean testOnly() {
        return "test".equals(scope);
    }
}
