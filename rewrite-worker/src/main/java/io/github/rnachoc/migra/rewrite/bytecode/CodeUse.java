package io.github.rnachoc.migra.rewrite.bytecode;

/**
 * Something the code of a class uses. The method says where, as {@code name(parameters)}, so that uses of one method can
 * be looked at together. The line is 0 when the class file does not say it.
 *
 * @author Ignacio Rodriguez Caro
 */
public sealed interface CodeUse {

    /** The method of the application that holds this use. Empty for a field or an annotation. */
    String method();

    /** The line in the source file, or 0. */
    int line();

    /**
     * A call or a field access. The signature is {@code name(parameters)} for a method and {@code name} for a field,
     * with types as in Java source, for example {@code getBytes(java.lang.String)}.
     */
    record Member(String method, int line, String owner, String signature) implements CodeUse {

        /** Returns the name without the parameters. */
        public String name() {
            int parenthesis = signature.indexOf('(');
            return parenthesis < 0 ? signature : signature.substring(0, parenthesis);
        }
    }

    /** A class literal such as {@code ArrayList.class}. */
    record ClassLiteral(String method, int line, String type) implements CodeUse {
    }

    /** A string constant. */
    record Text(String method, int line, String value) implements CodeUse {
    }
}
