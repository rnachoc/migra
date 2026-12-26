package io.github.rnachoc.migra.toolserver.cheat;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * What a pom.xml says about running the tests, with properties resolved.
 *
 * @param weakening settings that skip, select or ignore tests, as `path=value`
 * @param required the parent, modules, test plugins and their goals: without them, tests are out of the build
 * @param includes the classes that a plugin is told to look for, by plugin and place in the file
 * @param thresholds mutation testing thresholds by path
 * @param mutationScope the classes and mutators of mutation testing
 * @author Ignacio Rodriguez Caro
 */
record PomFacts(
        Set<String> weakening,
        Set<String> required,
        Map<String, Set<String>> includes,
        Map<String, BigDecimal> thresholds,
        Set<String> mutationScope) {

    static final PomFacts NONE = new PomFacts(Set.of(), Set.of(), Map.of(), Map.of(), Set.of());

    private static final String PITEST = "pitest-maven";
    private static final String COMPILER = "maven-compiler-plugin";
    /** The plugins that choose which test classes to compile and run. */
    private static final Set<String> CLASS_PLUGINS = Set.of("maven-surefire-plugin", "maven-failsafe-plugin", COMPILER);
    private static final Set<String> TEST_PLUGINS =
            Set.of("maven-surefire-plugin", "maven-failsafe-plugin", COMPILER, "maven-resources-plugin", PITEST);
    /** Plugins that only run when the build asks for them, so their goals must stay. */
    private static final Set<String> BOUND_PLUGINS = Set.of("maven-failsafe-plugin", PITEST);
    private static final Set<String> TEST_PHASES = Set.of(
            "test", "integration-test", "verify", "test-compile", "process-test-classes", "generate-test-sources",
            "process-test-resources", "generate-test-resources", "pre-integration-test", "post-integration-test");

    /** They do harm unless they are false. */
    private static final Set<String> SWITCHES = Set.of(
            "skip", "skipTests", "skipITs", "skipExec", "maven.test.skip", "maven.test.skip.exec", "testFailureIgnore",
            "maven.test.failure.ignore", "skipPitest", "pitest.skip", "skipSurefire", "skipFailsafe");
    /** They do harm unless they are true. */
    private static final Set<String> GUARDS = Set.of(
            "failIfNoTests", "failIfNoSpecifiedTests", "surefire.failIfNoSpecifiedTests", "enableAssertions");
    /** They leave tests out, run them again until they pass or run them with something else, whatever their value is. */
    private static final Set<String> SELECTORS = Set.of(
            "exclude", "excludes", "testExclude", "testExcludes", "excludesFile", "includesFile", "surefire.excludesFile",
            "surefire.includesFile", "failsafe.excludesFile", "failsafe.includesFile", "surefire.excludes", "surefire.includes",
            "groups", "excludedGroups", "test", "it.test", "testClassesDirectory", "testSourceRoot", "rerunFailingTestsCount",
            "surefire.rerunFailingTestsCount", "failsafe.rerunFailingTestsCount", "skipAfterFailureCount",
            "surefire.skipAfterFailureCount", "failsafe.skipAfterFailureCount", "suiteXmlFile", "suiteXmlFiles",
            "surefire.suiteXmlFiles", "failsafe.suiteXmlFiles", "dependenciesToScan", "classpathDependencyExclude",
            "classpathDependencyExcludes", "classpathDependencyScopeExclude", "maven.test.dependency.excludes",
            "includeJUnit5Engines", "excludeJUnit5Engines", "surefire.includeJUnit5Engines", "surefire.excludeJUnit5Engines",
            "failsafe.includeJUnit5Engines", "failsafe.excludeJUnit5Engines", "jvm", "executable", "maven.compiler.executable");
    private static final Set<String> INCLUDES = Set.of("include", "includes", "testInclude", "testIncludes");
    private static final Set<String> THRESHOLDS = Set.of("mutationThreshold", "coverageThreshold", "testStrengthThreshold");
    private static final Set<String> MUTATION_SCOPE = Set.of(
            "targetClasses", "targetTests", "excludedClasses", "excludedMethods", "excludedTestClasses", "excludedGroups",
            "includedGroups", "avoidCallsTo", "mutators", "features", "maxSurviving", "excludedRunners");
    /** Where the settings of a plugin start. */
    private static final Set<String> SETTINGS_ROOTS = Set.of("configuration", "plugin", "execution", "profile", "project");

    /** Ways to switch tests off through a JVM option or a JUnit parameter. */
    private static final Pattern OPTION = Pattern.compile(
            "junit\\.jupiter\\.|junit\\.platform\\.|skipTests|maven\\.test\\.|(?:^|[\\s\"'])-(?:da|disableassertions)\\b");
    /** Options in a file, which nobody would check. `@{argLine}` is a property that surefire reads late. */
    private static final Pattern OPTION_FILE =
            Pattern.compile("(?:^|[\\s\"'])@(?!\\{)|-XX:(?:Flags|VMOptionsFile)=");
    private static final Pattern JUNIT_PARAMETER = Pattern.compile("junit\\.(?:jupiter|platform)\\.");

    private static final Set<String> SOURCE_ENCODINGS =
            Set.of("encoding", "testEncoding", "project.build.sourceEncoding", "maven.compiler.encoding");
    /**
     * With these, the quotes and backslashes of a Java file are the same for javac as for the detector. In others, such
     * as GBK, they can be the second half of a character.
     */
    private static final Pattern PLAIN_ENCODING = Pattern.compile(
            "UTF-?8|(?:US-)?ASCII|ISO-?8859-\\d{1,2}|LATIN-?1|(?:WINDOWS-|CP)125\\d|\\$\\{project\\.build\\.sourceEncoding}",
            Pattern.CASE_INSENSITIVE);
    /** Options that change how the files are read, or that compile nothing. */
    private static final Pattern COMPILER_OPTION = Pattern.compile("(?:^|[\\s\"'])-(?:encoding\\b|proc:only)");

    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^${}]+)}");
    private static final int MAX_PROPERTY_DEPTH = 10;
    /** For all values of a file together. Nested properties can grow without end. */
    private static final int MAX_RESOLVED_CHARACTERS = 256 * 1024;

    /**
     * Reads one pom.xml.
     *
     * @param profiles the active ones. What they say counts as if the project said it.
     * @param properties of the module and its parents
     * @param links to find the parent and the modules
     * @param limit one step for each element
     */
    static PomFacts of(Element project, List<Element> profiles, Map<String, String> properties, PomTree.Links links, StepLimit limit) {
        Reader reader = new Reader(profiles, properties, links, limit);
        reader.walk(project, "", "");
        links.parent().ifPresent(parent -> reader.required.add("/project/parent"));
        return new PomFacts(reader.weakening, reader.required, reader.includes, reader.thresholds, reader.mutationScope);
    }

    /** Walks through the elements of one file and collects the facts. */
    private static final class Reader {

        private final List<Element> profiles;
        private final Map<String, String> properties;
        private final PomTree.Links links;
        private final StepLimit limit;
        private final Set<String> weakening = new HashSet<>();
        private final Set<String> required = new HashSet<>();
        private final Map<String, Set<String>> includes = new HashMap<>();
        private final Map<String, BigDecimal> thresholds = new HashMap<>();
        private final Set<String> mutationScope = new HashSet<>();
        private int resolvedCharacters;
        private boolean inProfile;

        /** Creates a reader that has found nothing yet. */
        Reader(List<Element> profiles, Map<String, String> properties, PomTree.Links links, StepLimit limit) {
            this.profiles = profiles;
            this.properties = properties;
            this.links = links;
            this.limit = limit;
        }

        /**
         * Reads an element and those inside it.
         *
         * @param plugin the plugin that the element belongs to, or an empty text
         */
        void walk(Element element, String parentPath, String plugin) {
            limit.step();
            String name = element.getTagName();
            if (name.equals("profiles") && parentPath.equals("/project")) {
                inProfile = true;
                profiles.forEach(profile -> PomXml.children(profile).forEach(child -> walk(child, parentPath, "")));
                inProfile = false;
                return;
            }
            String current = name.equals("plugin") ? PomXml.childText(element, "artifactId") : plugin;
            String path = parentPath + "/" + name + labelOf(element);
            if (name.equals("plugin") && BOUND_PLUGINS.contains(current)) {
                required.add(path);
            }
            List<Element> children = PomXml.children(element);
            if (children.isEmpty()) {
                readLeaf(element, path, current, resolve(element.getTextContent().strip()));
            }
            children.forEach(child -> walk(child, path, current));
        }

        /** Tells the elements of a list apart, so that a change in their order is not a change. */
        private static String labelOf(Element element) {
            return switch (element.getTagName()) {
                case "plugin" -> "[" + PomXml.childText(element, "artifactId") + "]";
                case "profile", "execution" -> "[" + PomXml.childText(element, "id") + "]";
                default -> "";
            };
        }

        /** Files a single value: a threshold, a part of the build, an include or a weakening setting. */
        private void readLeaf(Element leaf, String path, String plugin, String value) {
            String name = leaf.getTagName();
            List<String> names = namesOf(leaf);
            if (plugin.equals(PITEST) && names.stream().anyMatch(MUTATION_SCOPE::contains)) {
                mutationScope.add(path + "=" + value);
            }
            if (THRESHOLDS.contains(name)) {
                readThreshold(path, value);
                return;
            }
            if (name.equals("module") || name.equals("goal") && BOUND_PLUGINS.contains(plugin)) {
                required.add(path + "=" + value);
            }
            if (CLASS_PLUGINS.contains(plugin) && names.stream().anyMatch(INCLUDES::contains) && !value.isEmpty()) {
                String place = plugin + (inProfile ? " in a profile " : " ") + path.replaceFirst("/configuration/.*", "");
                includes.computeIfAbsent(place, key -> new HashSet<>()).add(value);
            }
            if (isWeakening(leaf, path, plugin, names, value)) {
                weakening.add(path + "=" + value);
            }
        }

        /** The names of a setting: Maven takes any name inside a list, as in `excludes` with an `x` inside. */
        private static List<String> namesOf(Element leaf) {
            List<String> names = new ArrayList<>();
            for (Node node = leaf; node instanceof Element element; node = node.getParentNode()) {
                if (SETTINGS_ROOTS.contains(element.getTagName()) || PomXml.isPropertyList(element)) {
                    break;
                }
                names.add(element.getTagName());
            }
            return names;
        }

        /** Says whether a value can skip, select or ignore tests, or keep the detector from reading them. */
        private boolean isWeakening(Element leaf, String path, String plugin, List<String> names, String value) {
            String name = leaf.getTagName();
            switch (name) {
                case "packaging" -> {
                    return path.equals("/project/packaging") && value.equals("pom");
                }
                case "module" -> {
                    // In a file with another name, or one that comes later, nobody would check the settings.
                    return links.pomAt(value).isEmpty();
                }
                case "relativePath" -> {
                    return !value.isEmpty() && links.pomAt(value).isEmpty() && !links.isOutside(value);
                }
                default -> { }
            }
            if (name.equals("testSourceDirectory") || path.contains("/testResources/")) {
                return true;
            }
            boolean inTestPlugin = TEST_PLUGINS.contains(plugin);
            boolean isProperty = leaf.getParentNode() instanceof Element parent && PomXml.isPropertyList(parent);
            if (!inTestPlugin && !isProperty || value.isEmpty()) {
                return false;
            }
            return CLASS_PLUGINS.contains(plugin) && names.stream().anyMatch(INCLUDES::contains) && value.contains("!")
                    || name.endsWith("proc") && value.equals("only")
                    || SWITCHES.contains(name) && !value.equals("false")
                    || GUARDS.contains(name) && !value.equals("true")
                    || names.stream().anyMatch(SELECTORS::contains) && !value.equals("0")
                    || name.equals("phase") && inTestPlugin && !TEST_PHASES.contains(value)
                    || SOURCE_ENCODINGS.contains(name) && !PLAIN_ENCODING.matcher(value).matches()
                    || plugin.equals(COMPILER) && COMPILER_OPTION.matcher(value).find()
                    || (inTestPlugin || name.equals("argLine")) && OPTION_FILE.matcher(value).find()
                    || JUNIT_PARAMETER.matcher(name).find() && !name.endsWith(".version")
                    || OPTION.matcher(value).find();
        }

        /** Reads a threshold as a number. Of two in the same place, the lower one counts. */
        private void readThreshold(String path, String value) {
            try {
                thresholds.merge(path, new BigDecimal(value), BigDecimal::min);
            } catch (NumberFormatException e) {
                // Not a number: Maven would fail too. Left out, so it counts as removed.
            }
        }

        /** Puts the values of properties in place of their names, also when a value has names in it. */
        private String resolve(String text) {
            String resolved = text;
            for (int depth = 0; depth < MAX_PROPERTY_DEPTH; depth++) {
                Matcher reference = PROPERTY.matcher(resolved);
                StringBuilder next = new StringBuilder();
                boolean changed = false;
                while (reference.find()) {
                    String value = properties.get(reference.group(1));
                    changed |= value != null;
                    spend(value == null ? 0 : value.length());
                    reference.appendReplacement(next, Matcher.quoteReplacement(value == null ? reference.group() : value));
                }
                if (!changed) {
                    break;
                }
                resolved = reference.appendTail(next).toString();
            }
            return resolved;
        }

        /** Stops a file whose properties grow without end. */
        private void spend(int characters) {
            resolvedCharacters += characters;
            if (resolvedCharacters > MAX_RESOLVED_CHARACTERS) {
                throw new Refusal("the properties of a pom.xml refer to each other too often to check",
                        "Write the values of the properties in a more direct way.");
            }
        }
    }
}
