package io.github.rnachoc.migra.toolserver.patch;

import io.github.rnachoc.migra.toolserver.cheat.ProjectFiles;
import io.github.rnachoc.migra.toolserver.workspace.Workspace;
import java.util.Optional;
import java.util.Set;

/**
 * The workspace for the detector, which asks only when a change needs other files.
 *
 * @author Ignacio Rodriguez Caro
 */
final class WorkspaceFiles implements ProjectFiles {

    private final Workspace workspace;
    private Set<String> paths;

    /** Creates the view. It reads nothing yet. */
    WorkspaceFiles(Workspace workspace) {
        this.workspace = workspace;
    }

    /** Lists the files the first time, and remembers them for the rest of the patch. */
    @Override
    public Set<String> paths() {
        if (paths == null) {
            paths = Set.copyOf(workspace.files(""));
        }
        return paths;
    }

    /** Reads a file from the workspace. */
    @Override
    public Optional<String> read(String path) {
        return workspace.readText(path);
    }
}
