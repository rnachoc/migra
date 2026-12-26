package io.github.rnachoc.migra.observer;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * Writes the source of a JUnit 4 test that expects what was observed.
 *
 * @author Ignacio Rodriguez Caro
 */
final class TestWriter {

    /** The end of the name of every test class that this program proposes. */
    static final String SUFFIX = "CharacterizationTest";

    /** An exception without a message or a cause: a library or the JVM made it. */
    private static final Pattern FROM_A_LIBRARY = Pattern.compile("throws \\w+( after .*)?", Pattern.DOTALL);

    private final String packageName;
    private final Class<?> type;
    private final Imports imports;
    private final StringBuilder methods = new StringBuilder();

    /** Creates a writer for the test of one class. */
    TestWriter(String packageName, Class<?> type) {
        this.packageName = packageName;
        this.type = type;
        this.imports = new Imports(type);
        imports.name(Observed.class);
    }

    /** Adds a test method with one check for each call. */
    void add(String name, String description, Map<Call, String> cases) {
        Observed observed = new Observed(packageName);
        methods.append("\n    /** ").append(description).append(" */\n    @Test\n    public void ").append(name)
                .append("() {\n");
        for (Map.Entry<Call, String> entry : cases.entrySet()) {
            methods.append("        assertEquals(").append(Argument.quote(entry.getValue()))
                    .append(",\n                observed.").append(method(entry.getValue())).append("(() -> ").append(entry.getKey().code(observed, imports)).append("));\n");
        }
        methods.append("    }\n");
    }

    /** Returns the method of the helper that a test compares with a recorded text. */
    private static String method(String recorded) {
        return FROM_A_LIBRARY.matcher(recorded).matches() ? "failure" : "outcome";
    }

    /** Says whether there is anything to test. */
    boolean isEmpty() {
        return methods.length() == 0;
    }

    /** Returns the path of the source file inside a source directory. */
    String path() {
        return type.getName().replace('.', '/') + SUFFIX + ".java";
    }

    /** Returns the whole source file. */
    String source() {
        return "package " + type.getPackage().getName() + ";\n\n"
                + "import static org.junit.Assert.assertEquals;\n\n"
                + imports.lines("org.junit.Test") + "\n"
                + "/**\n * Records what " + type.getSimpleName() + " does today, right or wrong. Made by Migra from the running"
                + " code, not by a person.\n */\n"
                + "public class " + type.getSimpleName() + SUFFIX + " {\n\n"
                + "    private final Observed observed = new Observed(" + Argument.quote(packageName) + ");\n"
                + methods + "}\n";
    }
}
