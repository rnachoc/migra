package io.github.rnachoc.migra.rewrite.bytecode;

import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.constantpool.Utf8Entry;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Finds every class a class file refers to by reading its constant pool, which holds the names in code, signatures and
 * annotations alike. A string constant that looks like a descriptor counts too: that is rare, and worth a look.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ReferencedTypes {

    /** Not meant to be created. */
    private ReferencedTypes() {
    }

    /** Returns the binary names, ordered. */
    static SortedSet<String> of(ClassModel model) {
        SortedSet<String> names = new TreeSet<>();
        for (PoolEntry entry : model.constantPool()) {
            switch (entry) {
                case ClassEntry type when !type.asInternalName().startsWith("[") ->
                        names.add(type.asInternalName().replace('/', '.'));
                case ClassEntry array -> addDescriptorTypes(array.asInternalName(), names);
                case Utf8Entry text -> addDescriptorTypes(text.stringValue(), names);
                default -> { }
            }
        }
        return names;
    }

    /**
     * Adds the classes that a descriptor or a generic signature names: {@code L}, a name with a slash, and {@code ;} or
     * {@code <}. It reads the text once, whatever the text is.
     */
    private static void addDescriptorTypes(String text, SortedSet<String> names) {
        int start = text.indexOf('L');
        while (start >= 0) {
            int end = start + 1;
            while (end < text.length() && (text.charAt(end) == '/' || Character.isJavaIdentifierPart(text.charAt(end)))) {
                end++;
            }
            String name = text.substring(start + 1, end);
            if (end < text.length() && (text.charAt(end) == ';' || text.charAt(end) == '<')
                    && name.indexOf('/') > 0 && !name.endsWith("/")) {
                names.add(name.replace('/', '.'));
            }
            start = text.indexOf('L', end);
        }
    }
}
