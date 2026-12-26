package io.github.rnachoc.migra.toolserver.cheat;

import java.util.List;

/**
 * What the detector knows about one method.
 *
 * @param parameterTypes the types of its parameters, without packages and generics
 * @param test whether it is a test in this class or in the classes that extend it
 * @param runs whether a test engine runs it as a test of this class, so not in an abstract class
 * @param disabling annotations that can switch it off, tags included
 * @param annotations names of annotations that may be of the project itself
 * @param assumptions calls and exceptions that end the test without a failure
 * @param returns `return` statements of the method itself
 * @param swallowed catch blocks that hide the exception, and jumps out of finally blocks
 * @param tally its own assertions
 * @param helperCalls calls to methods that may be helpers of the same class
 * @author Ignacio Rodriguez Caro
 */
record MethodFacts(
        String name,
        List<String> parameterTypes,
        boolean test,
        boolean runs,
        int disabling,
        List<String> annotations,
        int assumptions,
        int returns,
        int swallowed,
        Tally tally,
        List<HelperCall> helperCalls) {

    /** How a method calls another: always, only in some runs, or where the test needs a failure. */
    enum Mode { ALWAYS, SOMETIMES, EXPECTED_TO_FAIL }

    /** A call to a method of the same class. */
    record HelperCall(String name, int arguments, Mode mode) {

        /** Returns the key of the methods that this can be a call to. */
        String key() {
            return name + "/" + arguments;
        }
    }

    /** Returns what tells methods of a class apart here: the name and the number of parameters. */
    String key() {
        return name + "/" + parameterTypes.size();
    }

    /** Returns what tells overloads apart: the name and the types of the parameters. */
    String signature() {
        return name + parameterTypes;
    }

    /** Returns the method as a class has it that inherits it: whether it runs depends on that class. */
    MethodFacts inheritedBy(ClassFacts type) {
        return new MethodFacts(name, parameterTypes, test, test && type.runs(), disabling, annotations, assumptions, returns,
                swallowed, tally, helperCalls);
    }
}
