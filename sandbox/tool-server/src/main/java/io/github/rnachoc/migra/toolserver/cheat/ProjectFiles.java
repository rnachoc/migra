package io.github.rnachoc.migra.toolserver.cheat;

import java.util.Optional;
import java.util.Set;

/**
 * The text files of the project before the patch. A change can depend on files that it does not touch.
 *
 * @author Ignacio Rodriguez Caro
 */
public interface ProjectFiles {

    /** The paths of all files, relative to the project, with `/`. */
    Set<String> paths();

    /** The content of a file, or nothing if it is not a text file of a normal size. */
    Optional<String> read(String path);
}
