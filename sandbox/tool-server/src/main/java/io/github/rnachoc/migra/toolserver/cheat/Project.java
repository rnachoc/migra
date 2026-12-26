package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The Java files of the project at one moment, to follow a name from one file to another.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Project {

    /** How much text a search reads for one step of the limit. */
    private static final int CHARACTERS_PER_STEP = 1_000;

    private final ProjectFiles files;
    private final JavaSourceReader reader;
    private final StepLimit limit;
    private final Map<String, SourceFacts> facts = new HashMap<>();
    private final Map<String, String> texts = new HashMap<>();
    private final Map<String, ClassFacts> completed = new HashMap<>();
    private Map<String, List<String>> pathsByFileName;

    /** A class and the file it is in. */
    private record Located(String path, SourceFacts file, ClassFacts type) {

        /** Returns a text that no other class of the project has. */
        String key() {
            return path + "#" + type.name();
        }
    }

    /** Creates a project. Files are read when a name leads to them. */
    Project(ProjectFiles files, JavaSourceReader reader, StepLimit limit) {
        this.files = files;
        this.reader = reader;
        this.limit = limit;
    }

    /** For the files of the patch, which are read already and have to be valid. */
    void add(String path, SourceFacts file) {
        facts.put(path, file);
    }

    /** The class with the methods that it inherits from other classes of the project. */
    ClassFacts complete(String path, SourceFacts file, ClassFacts type) {
        return complete(new Located(path, file, type), new HashSet<>());
    }

    /** Adds the methods of the supertypes, and those of their supertypes. Each class is completed only once. */
    private ClassFacts complete(Located start, Set<String> open) {
        ClassFacts known = completed.get(start.key());
        if (known != null) {
            return known;
        }
        ClassFacts all = start.type();
        if (!open.add(start.key())) {
            // A class that extends itself. The compiler will say so.
            return all;
        }
        for (String supertype : start.type().supertypes()) {
            Optional<Located> found = find(start, supertype);
            if (found.isPresent()) {
                ClassFacts parent = complete(found.get(), open);
                limit.spend(parent.methods().size());
                all = all.inheriting(parent);
            }
        }
        open.remove(start.key());
        completed.put(start.key(), all);
        return all;
    }

    /** Creates a counter for the assertions of a class that is complete, with the methods of the classes around it. */
    AssertionCounter counterFor(String path, SourceFacts file, ClassFacts type) {
        int dot = type.name().lastIndexOf('.');
        AssertionCounter outer = dot < 0 ? null : file.classNamed(type.name().substring(0, dot))
                .map(around -> counterFor(path, file, complete(path, file, around)))
                .orElse(null);
        return new AssertionCounter(type, outer, limit);
    }

    /**
     * Says whether a test class that extends this one has a method with assertions, and with the same name and number of
     * parameters, but other types. Java could then call this method instead.
     */
    boolean takesCallsFromSubclass(String path, SourceFacts file, ClassFacts type, MethodFacts method) {
        String parent = new Located(path, file, type).key();
        return files.paths().stream()
                .filter(candidate -> candidate.endsWith(".java") && JavaRules.isTestSource(candidate))
                .filter(candidate -> mentions(candidate, method.name()))
                .flatMap(candidate -> factsOf(candidate).classes().stream()
                        .map(found -> new Located(candidate, factsOf(candidate), found)))
                .filter(found -> hasOtherAssertion(found, method))
                .anyMatch(found -> descendsFrom(found, parent, new HashSet<>()));
    }

    /** Says whether a class declares an overload of a method that has assertions. */
    private boolean hasOtherAssertion(Located place, MethodFacts method) {
        List<MethodFacts> overloads = place.type().methods().stream()
                .filter(other -> other.key().equals(method.key()) && !other.signature().equals(method.signature()))
                .toList();
        return !overloads.isEmpty() && counterFor(place.path(), place.file(), complete(place, new HashSet<>())).of(overloads).total() > 0;
    }

    /** Says whether a class extends another one, at any distance. */
    private boolean descendsFrom(Located place, String parent, Set<String> seen) {
        return place.type().supertypes().stream()
                .flatMap(name -> find(place, name).stream())
                .filter(found -> seen.add(found.key()))
                .anyMatch(found -> found.key().equals(parent) || descendsFrom(found, parent, seen));
    }

    /** Says whether the text of a file has a name in it, so that most files are never parsed. */
    private boolean mentions(String path, String name) {
        if (facts.containsKey(path)) {
            return true;
        }
        String text = texts.computeIfAbsent(path, key -> files.read(key).orElse(""));
        limit.spend(1 + text.length() / CHARACTERS_PER_STEP);
        return text.contains(name);
    }

    /** How many of these annotations of the project can switch a test off, because of the annotations they have. */
    int disabling(String path, SourceFacts file, ClassFacts type, List<String> annotations) {
        return (int) annotations.stream()
                .filter(name -> canDisable(new Located(path, file, type), name, new HashSet<>()))
                .count();
    }

    /** Says whether an annotation of the project has one that switches tests off, at any depth. */
    private boolean canDisable(Located place, String annotation, Set<String> seen) {
        return find(place, annotation)
                .filter(found -> seen.add(found.key()))
                .filter(found -> found.type().disabling() > 0
                        || found.type().annotations().stream().anyMatch(name -> canDisable(found, name, seen)))
                .isPresent();
    }

    /** Finds a class by its name as written in another class, in the order that Java looks for it. */
    private Optional<Located> find(Located place, String written) {
        Optional<Located> sameFile = place.file().classes().stream()
                .filter(type -> type.name().equals(written) || type.name().endsWith("." + written))
                .max(Comparator.comparingInt(type -> commonStart(type.name(), place.type().name())))
                .map(type -> new Located(place.path(), place.file(), type));
        if (sameFile.isPresent()) {
            return sameFile;
        }
        int dot = written.indexOf('.');
        String first = dot < 0 ? written : written.substring(0, dot);
        String imported = place.file().imports().get(first);
        List<String> candidates = new ArrayList<>();
        if (imported != null) {
            candidates.add(imported + written.substring(first.length()));
        } else {
            candidates.add(qualified(place.file().packageName(), written));
            place.file().openImports().forEach(open -> candidates.add(qualified(open, written)));
            candidates.add(written);
        }
        return candidates.stream().flatMap(name -> findQualified(place.path(), name).stream()).findFirst();
    }

    /** Returns the full name of a class in a package. The default package has no name. */
    private static String qualified(String packageName, String name) {
        return packageName.isEmpty() ? name : packageName + "." + name;
    }

    /** `com.brisa.Base.Inner` is the class `Base.Inner` in `com/brisa/Base.java`. */
    private Optional<Located> findQualified(String from, String name) {
        List<String> segments = List.of(name.split("\\."));
        int classStart = 0;
        while (classStart < segments.size() - 1 && Character.isLowerCase(segments.get(classStart).charAt(0))) {
            classStart++;
        }
        String file = String.join("/", segments.subList(0, classStart + 1)) + ".java";
        String type = String.join(".", segments.subList(classStart, segments.size()));
        return pathsOf(segments.get(classStart) + ".java").stream()
                .filter(path -> path.equals(file) || path.endsWith("/" + file))
                .max(Comparator.comparingInt(path -> commonStart(path, from)))
                .flatMap(path -> factsOf(path).classNamed(type).map(found -> new Located(path, factsOf(path), found)));
    }

    /** Returns the Java files with this name, in any directory. */
    private List<String> pathsOf(String fileName) {
        if (pathsByFileName == null) {
            pathsByFileName = files.paths().stream()
                    .filter(path -> path.endsWith(".java"))
                    .sorted()
                    .collect(Collectors.groupingBy(path -> path.substring(path.lastIndexOf('/') + 1)));
        }
        return pathsByFileName.getOrDefault(fileName, List.of());
    }

    /** Returns the facts of a file, which is read only once. */
    private SourceFacts factsOf(String path) {
        SourceFacts known = facts.get(path);
        if (known == null) {
            known = files.read(path).map(source -> readUnchanged(path, source)).orElse(SourceFacts.NONE);
            facts.put(path, known);
        }
        return known;
    }

    /** A file that the patch does not touch may be broken. Then nothing is known about it, before and after. */
    private SourceFacts readUnchanged(String path, String source) {
        try {
            return reader.read(path, source);
        } catch (Refusal e) {
            return SourceFacts.NONE;
        }
    }

    /** Returns how many characters two texts share at the start: a file nearby wins over one far away. */
    private static int commonStart(String one, String other) {
        int length = 0;
        while (length < Math.min(one.length(), other.length()) && one.charAt(length) == other.charAt(length)) {
            length++;
        }
        return length;
    }
}
