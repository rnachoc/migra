package io.github.rnachoc.migra.rewrite.jdk;

import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Knows which public classes and members each JDK release has. The data is the one that {@code javac --release} uses,
 * and it is part of the JDK that runs the analyzer, so there is no list to keep by hand.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class JdkReleases {

    /** The release the legacy application runs on. */
    public static final int LEGACY = 8;
    /** The releases the migration stops at, in order. */
    public static final List<Integer> TARGETS = List.of(11, 17, 25);

    private final Map<Integer, Release> releases = new HashMap<>();
    private final Map<String, OptionalInt> removedClasses = new HashMap<>();

    /** Says whether the legacy JDK has this public class. */
    public boolean legacyHas(String binaryName) {
        return release(LEGACY).type(binaryName) != null;
    }

    /** Returns the first target release without a class that the legacy JDK had. */
    public OptionalInt classRemovedIn(String binaryName) {
        return removedClasses.computeIfAbsent(binaryName, name -> {
            if (!legacyHas(name)) {
                return OptionalInt.empty();
            }
            return TARGETS.stream().filter(target -> release(target).type(name) == null)
                    .mapToInt(Integer::intValue).findFirst();
        });
    }

    /**
     * Returns the first target release where a class is still there and one of its members is not.
     *
     * @param signature {@code name(parameters)} of a method or {@code name} of a field, with types as in Java source
     */
    public OptionalInt memberRemovedIn(String owner, String signature) {
        if (!release(LEGACY).members(owner).contains(signature)) {
            return OptionalInt.empty();
        }
        return TARGETS.stream()
                .filter(target -> release(target).type(owner) != null
                        && !release(target).members(owner).contains(signature))
                .mapToInt(Integer::intValue).findFirst();
    }

    /** Returns the data of a release, loaded once. */
    private Release release(int number) {
        return releases.computeIfAbsent(number, Release::load);
    }

    /**
     * The public API of one release, as the compiler sees it.
     *
     * @author Ignacio Rodriguez Caro
     */
    private record Release(Elements elements, Types types, Map<String, Set<String>> members) {

        /** Starts a compilation of an empty class for the release and keeps its view of the JDK. */
        static Release load(int number) {
            JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
            List<String> options = List.of("--release", String.valueOf(number), "-proc:none");
            JavacTask task = (JavacTask) compiler.getTask(null, null, _ -> { }, options, null, List.of(emptyClass()));
            try {
                task.analyze();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return new Release(task.getElements(), task.getTypes(), new HashMap<>());
        }

        /** Returns a class, or {@code null} when the release does not have it. */
        TypeElement type(String binaryName) {
            return elements.getTypeElement(binaryName.replace('$', '.'));
        }

        /** Returns the signatures of all members of a class, inherited ones too. The return type is left out. */
        Set<String> members(String binaryName) {
            return members.computeIfAbsent(binaryName, name -> {
                Set<String> found = new HashSet<>();
                TypeElement type = type(name);
                if (type != null) {
                    elements.getAllMembers(type).forEach(member -> found.add(signature(member)));
                }
                return found;
            });
        }

        /** Returns the signature of a member in the form of {@link #memberRemovedIn}. */
        private String signature(Element member) {
            String name = member.getSimpleName().toString();
            if (!(member instanceof ExecutableElement method)) {
                return name;
            }
            return method.getParameters().stream().map(parameter -> types.erasure(parameter.asType()).toString())
                    .collect(Collectors.joining(",", name + "(", ")"));
        }

        /** Returns the source the compiler gets, because it needs one. */
        private static JavaFileObject emptyClass() {
            return new SimpleJavaFileObject(URI.create("string:///Empty.java"), JavaFileObject.Kind.SOURCE) {
                /** Returns the text of the class. */
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return "class Empty { }";
                }
            };
        }
    }
}
