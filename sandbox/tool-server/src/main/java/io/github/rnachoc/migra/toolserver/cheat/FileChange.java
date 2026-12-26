package io.github.rnachoc.migra.toolserver.cheat;

/**
 * The content of a file before and after a patch. Null means that the file does not exist on that side.
 *
 * @author Ignacio Rodriguez Caro
 */
public record FileChange(String path, String before, String after) {

    /** Says whether it is a Java file. */
    boolean isJava() {
        return path.endsWith(".java");
    }

    /** Says whether it is a pom.xml. */
    boolean isPom() {
        return isPom(path);
    }

    /** Says whether a path is a pom.xml, in any directory. */
    public static boolean isPom(String path) {
        return path.equals("pom.xml") || path.endsWith("/pom.xml");
    }
}
