package io.github.rnachoc.migra.toolserver.cheat;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the detector knows about one Java file.
 *
 * @param imports full names of the imported classes, by simple name
 * @param openImports the packages and classes of imports that end in `*`, static ones not included
 * @param expectations literals in assertions and in the data of parameterized tests, with how often each appears
 * @param risks how often the file has each thing that a patch must not add
 * @param replacements declared classes and methods with the name of one of a test library, with how often each appears
 * @param emptyAssertions names of methods that look like assertions and check nothing
 * @author Ignacio Rodriguez Caro
 */
record SourceFacts(
        String packageName,
        Map<String, String> imports,
        List<String> openImports,
        List<ClassFacts> classes,
        Map<String, Integer> expectations,
        Map<Risk, Integer> risks,
        Map<String, Integer> replacements,
        List<String> emptyAssertions) {

    static final SourceFacts NONE = new SourceFacts("", Map.of(), List.of(), List.of(), Map.of(), Map.of(), Map.of(), List.of());

    /** Returns the class with this name inside the file. */
    Optional<ClassFacts> classNamed(String name) {
        return classes.stream().filter(type -> type.name().equals(name)).findFirst();
    }

    /** Says whether a method in the file is a test. */
    boolean hasTests() {
        return classes.stream().flatMap(type -> type.methods().stream()).anyMatch(MethodFacts::test);
    }
}
