package io.github.rnachoc.migra.toolserver.cheat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the detector knows about one class.
 *
 * @param name the name inside its package, for example `OrderTest.Closed`
 * @param runs whether a test engine runs the tests of this class, so not for an abstract class
 * @param supertypes the names after `extends` and `implements`, as written
 * @param disabling annotations that can switch the class off
 * @param annotations names of annotations that may be of the project itself
 * @param swallowed catch blocks and finally blocks that hide an exception, outside its methods
 * @param methods its own methods, or also the inherited ones in a class that {@link Project} completed
 * @author Ignacio Rodriguez Caro
 */
record ClassFacts(
        String name,
        boolean runs,
        List<String> supertypes,
        int disabling,
        List<String> annotations,
        int swallowed,
        List<MethodFacts> methods) {

    static final ClassFacts NONE = new ClassFacts("", false, List.of(), 0, List.of(), 0, List.of());

    /** Methods by name and number of parameters. Overloads with the same number count as one. */
    Map<String, List<MethodFacts>> methodsByKey() {
        return methods.stream().collect(Collectors.groupingBy(MethodFacts::key, LinkedHashMap::new, Collectors.toList()));
    }

    /** Returns how many places of the class hide an exception, those of its methods included. */
    int allSwallowed() {
        return swallowed + methods.stream().mapToInt(MethodFacts::swallowed).sum();
    }

    /** Returns the sum of what every method has itself, each one once. */
    Tally allAssertions() {
        return methods.stream().map(MethodFacts::tally).reduce(Tally.NONE, Tally::plus);
    }

    /** This class with the methods of a supertype that it does not replace. An overload with other types is another method. */
    ClassFacts inheriting(ClassFacts supertype) {
        Set<String> declared = methods.stream().map(MethodFacts::signature).collect(Collectors.toSet());
        List<MethodFacts> all = Stream.concat(
                        methods.stream(),
                        supertype.methods().stream()
                                .filter(method -> !declared.contains(method.signature()))
                                .map(method -> method.inheritedBy(this)))
                .toList();
        return new ClassFacts(name, runs, supertypes, disabling, annotations, swallowed, all);
    }
}
