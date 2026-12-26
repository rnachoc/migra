package io.github.rnachoc.migra.observer;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/**
 * Collects the classes that a source file uses, so that the file can name them without their package.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Imports {

    private final Class<?> owner;
    private final Map<String, Class<?>> names = new HashMap<String, Class<?>>();

    /** Creates the imports of the test of a class, which is in the same package. */
    Imports(Class<?> owner) {
        this.owner = owner;
        names.put(owner.getSimpleName(), owner);
        names.put("Test", null);
    }

    /** Returns the name to write for a class. It has the package only when another class has the same short name. */
    String name(Class<?> type) {
        if (type.isPrimitive()) {
            return type.getName();
        }
        if (!names.containsKey(type.getSimpleName())) {
            names.put(type.getSimpleName(), type);
        }
        return names.get(type.getSimpleName()) == type ? type.getSimpleName() : type.getCanonicalName();
    }

    /** Returns the import statements in order, with some other classes that are given by name. */
    String lines(String... others) {
        TreeSet<String> lines = new TreeSet<String>();
        for (String other : others) {
            lines.add("import " + other + ";\n");
        }
        for (Class<?> type : names.values()) {
            boolean known = type == null || type.getEnclosingClass() == null && (type.getPackage() == owner.getPackage()
                    || type.getName().startsWith("java.lang."));
            if (!known) {
                lines.add("import " + type.getCanonicalName() + ";\n");
            }
        }
        return String.join("", lines);
    }
}
