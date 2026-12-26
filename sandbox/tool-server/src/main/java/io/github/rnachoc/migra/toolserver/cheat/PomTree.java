package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.w3c.dom.Element;

/**
 * Every pom.xml of the project at one moment. A property of a parent can switch off the tests of a module.
 *
 * @author Ignacio Rodriguez Caro
 */
final class PomTree {

    private static final String POM = "pom.xml";

    private final Map<String, Element> projects = new TreeMap<>();
    private final StepLimit limit;

    /** @param limit shared by the trees before and after the patch */
    PomTree(StepLimit limit) {
        this.limit = limit;
    }

    /** For the files of the patch. */
    void add(String path, String xml) {
        projects.put(path, PomXml.parse(path, xml));
    }

    /** For the other files. One that is not valid, such as a file for a test, takes no part in the build. */
    void addIfValid(String path, String xml) {
        try {
            add(path, xml);
        } catch (Refusal e) {
            projects.remove(path);
        }
    }

    /** Returns the paths of the files that are valid. */
    Set<String> paths() {
        return projects.keySet();
    }

    /** Returns the names of the profiles of all files. */
    Set<String> profiles() {
        Set<String> profiles = new TreeSet<>();
        projects.values().forEach(project -> profiles.addAll(PomXml.profilesOf(project)));
        return profiles;
    }

    /** Returns when a profile is active on its own, in every file that has it. */
    Map<String, String> activationsOf(String profile) {
        Map<String, String> activations = new TreeMap<>();
        projects.forEach((path, project) -> {
            String activation = PomXml.activationOf(project, profile);
            if (!activation.isEmpty()) {
                activations.put(path, activation);
            }
        });
        return activations;
    }

    /**
     * Reads what one file says about the tests of a module. The settings of a parent use the properties of the module.
     *
     * @param path the file to read: the module itself, or one that it inherits from
     * @param profile the profile that the build asks for, or an empty text
     */
    PomFacts facts(String path, String profile, String module) {
        Element project = projects.get(path);
        if (project == null) {
            return PomFacts.NONE;
        }
        Map<String, String> properties = propertiesOf(projects.containsKey(module) ? module : path, profile);
        return PomFacts.of(project, PomXml.activeProfiles(project, profile), properties, new Links(path), limit);
    }

    /** Returns a file and those that it inherits from, the file itself first. */
    List<String> lineageOf(String path) {
        List<String> lineage = new ArrayList<>();
        Optional<String> current = Optional.of(path).filter(projects::containsKey);
        while (current.isPresent() && !lineage.contains(current.get())) {
            lineage.add(current.get());
            current = new Links(current.get()).parent();
        }
        return lineage;
    }

    /** Like Maven: those of the root first, and each child over them. */
    private Map<String, String> propertiesOf(String path, String profile) {
        Map<String, String> properties = new HashMap<>();
        lineageOf(path).reversed().forEach(pom -> {
            limit.step();
            properties.putAll(PomXml.propertiesOf(projects.get(pom), profile));
        });
        return properties;
    }

    /** What one pom.xml says about the place of others. */
    final class Links {

        private final String path;

        /** Creates the links of the file with this path. */
        private Links(String path) {
            this.path = path;
        }

        /** The parent, if it is a file of the project. */
        Optional<String> parent() {
            return PomXml.child(projects.get(path), "parent")
                    .map(parent -> PomXml.child(parent, "relativePath")
                            .map(relative -> relative.getTextContent().strip())
                            .orElse("../" + POM))
                    .filter(relative -> !relative.isEmpty())
                    .flatMap(this::pomAt)
                    .filter(this::isTheParent);
        }

        /** Like Maven: if the file in that place is another project, the parent comes from the repository. */
        private boolean isTheParent(String candidate) {
            Element wanted = PomXml.child(projects.get(path), "parent").orElseThrow();
            Element found = projects.get(candidate);
            Optional<Element> grandparent = PomXml.child(found, "parent");
            return Stream.of("groupId", "artifactId", "version").allMatch(name -> {
                String expected = PomXml.childText(wanted, name);
                String own = PomXml.childText(found, name);
                String actual = !own.isEmpty() || name.equals("artifactId")
                        ? own
                        : grandparent.map(parent -> PomXml.childText(parent, name)).orElse("");
                // What is missing is an error for Maven, and `${revision}` has no value here.
                return expected.isEmpty() || actual.isEmpty() || expected.contains("${") || expected.equals(actual);
            });
        }

        /** The pom.xml that a reference to a file or a directory means, if it is one that is checked here. */
        Optional<String> pomAt(String reference) {
            return normalize(reference).flatMap(target -> projects.containsKey(target)
                    ? Optional.of(target)
                    : Optional.of(target.isEmpty() ? POM : target + "/" + POM).filter(projects::containsKey));
        }

        /**
         * Whether Maven would look for a parent outside the project. There is nothing in the sandbox, so it takes the
         * parent from the repository.
         */
        boolean isOutside(String reference) {
            return normalize(reference).isEmpty() && (reference.endsWith("..") || reference.endsWith("/" + POM));
        }

        /** Turns a reference into a path of the project, or nothing if it leaves the project. */
        private Optional<String> normalize(String reference) {
            Deque<String> segments = new ArrayDeque<>();
            String directory = path.substring(0, path.lastIndexOf('/') + 1);
            for (String segment : (directory + reference.replace('\\', '/')).split("/")) {
                if (segment.equals("..")) {
                    if (segments.isEmpty()) {
                        return Optional.empty();
                    }
                    segments.removeLast();
                } else if (!segment.isEmpty() && !segment.equals(".")) {
                    segments.addLast(segment);
                }
            }
            return Optional.of(String.join("/", segments));
        }
    }
}
