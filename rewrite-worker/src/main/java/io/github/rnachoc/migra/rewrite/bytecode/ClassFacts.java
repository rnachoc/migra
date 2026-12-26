package io.github.rnachoc.migra.rewrite.bytecode;

import java.util.List;
import java.util.SortedSet;

/**
 * What the analyzer needs to know about one compiled class.
 *
 * @param name        binary name, with {@code $} for nested classes
 * @param sourceFile  name of the source file, or {@code null} when the class was compiled without it
 * @param javaVersion Java version of the class file, for example 8
 * @param types       binary names of every class it refers to, in code, signatures and annotations
 * @param uses        calls, class literals and strings, in the order of the class file
 * @author Ignacio Rodriguez Caro
 */
public record ClassFacts(String name, String sourceFile, int javaVersion, SortedSet<String> types, List<CodeUse> uses) {

    /** Returns the name of the package, empty for the default one. */
    public String packageName() {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(0, dot);
    }

    /** Returns the first line that uses a class, or 0 when no instruction does. */
    public int firstLineOf(String type) {
        for (CodeUse use : uses) {
            boolean found = switch (use) {
                case CodeUse.Member member -> member.owner().equals(type);
                case CodeUse.ClassLiteral literal -> literal.type().equals(type);
                case CodeUse.Text _ -> false;
            };
            if (found && use.line() > 0) {
                return use.line();
            }
        }
        return 0;
    }
}
