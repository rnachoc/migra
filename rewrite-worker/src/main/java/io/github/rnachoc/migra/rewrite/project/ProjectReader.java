package io.github.rnachoc.migra.rewrite.project;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the modules of an application from two files that Maven wrote during the build: the effective POM of the whole
 * application and the dependency tree of each module. Both come from a build of code nobody trusts, so every path in
 * them has to stay inside the application.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ProjectReader {

    /** Written by the build at the root, for all modules. */
    public static final String EFFECTIVE_POM = "target/migra-effective-pom.xml";
    /** Written by the build in each module. */
    public static final String DEPENDENCY_TREE = "target/migra-tree.json";

    private static final String WAR_PLUGIN = "maven-war-plugin";

    private final Path app;
    private final String buildRoot;
    private final JsonMapper json = JsonMapper.builder().build();

    /**
     * Creates a reader.
     *
     * @param app       directory of the application
     * @param buildRoot path that directory had during the build, which is the one the effective POM names
     */
    public ProjectReader(Path app, String buildRoot) {
        this.app = app.toAbsolutePath().normalize();
        this.buildRoot = buildRoot;
    }

    /** Returns the modules, ordered by path. */
    public List<AppModule> read() {
        Element root = SafeXml.parse(app.resolve(EFFECTIVE_POM)).getDocumentElement();
        List<Element> projects = "projects".equals(root.getLocalName()) ? children(root, "project") : List.of(root);
        List<AppModule> modules = new ArrayList<>();
        for (Element project : projects) {
            modules.add(module(project));
        }
        modules.sort(Comparator.comparing(AppModule::path));
        return List.copyOf(modules);
    }

    /** Builds one module from its effective POM. */
    private AppModule module(Element project) {
        Element build = child(project, "build")
                .orElseThrow(() -> new AnalysisException("a project of the effective POM has no build section"));
        // The build directory is always <module>/target, unless the project moves it.
        Path sources = inside(text(build, "sourceDirectory"));
        Path buildDirectory = inside(text(build, "directory"));
        Path directory = moduleDirectory(buildDirectory, sources);
        String path = app.equals(directory) ? "." : app.relativize(directory).toString().replace('\\', '/');
        return new AppModule(path, directory, text(project, "groupId"), text(project, "artifactId"),
                child(project, "packaging").map(Element::getTextContent).map(String::strip).orElse("jar"),
                sources, inside(text(build, "testSourceDirectory")),
                inside(text(build, "outputDirectory")), inside(text(build, "testOutputDirectory")),
                configuration(build, directory, List.of(sources, buildDirectory)), plugins(build),
                dependencies(directory));
    }

    /**
     * Returns where the configuration is. A directory of the POM that holds the sources or the build, or that is outside
     * the application, is only named: Maven takes a few files from it, and the rest is not configuration.
     */
    private ConfigDirectories configuration(Element build, Path module, List<Path> notConfiguration) {
        List<Path> main = new ArrayList<>(List.of(module.resolve("src/main")));
        List<Path> test = new ArrayList<>(List.of(module.resolve("src/test")));
        List<String> unread = new ArrayList<>();
        List<String> mainPaths = new ArrayList<>(directories(build, "resources", "resource"));
        mainPaths.addAll(webDirectories(build));
        for (String path : mainPaths) {
            configurationDirectory(path, module, notConfiguration).ifPresentOrElse(main::add, () -> unread.add(path));
        }
        for (String path : directories(build, "testResources", "testResource")) {
            configurationDirectory(path, module, notConfiguration).ifPresentOrElse(test::add, () -> unread.add(path));
        }
        return new ConfigDirectories(ConfigDirectories.outermost(main), ConfigDirectories.outermost(test),
                List.copyOf(unread));
    }

    /** Returns one directory of the POM if it can be read as configuration. */
    private Optional<Path> configurationDirectory(String path, Path module, List<Path> notConfiguration) {
        // Maven makes the paths of the resources absolute, and leaves those of a plugin as they are.
        Optional<Path> directory = path.startsWith("/") ? find(path)
                : Optional.of(module.resolve(path).normalize()).filter(found -> found.startsWith(app));
        return directory.filter(found -> notConfiguration.stream().noneMatch(other -> other.startsWith(found)));
    }

    /** Returns the {@code directory} of each entry of a list, such as the resources of a build. */
    private static List<String> directories(Element parent, String list, String entry) {
        return child(parent, list).stream().flatMap(found -> children(found, entry).stream())
                .flatMap(found -> child(found, "directory").stream())
                .map(Element::getTextContent).map(String::strip).toList();
    }

    /** Returns the directories that the plugin for web applications takes files from, if its configuration has any. */
    private static List<String> webDirectories(Element build) {
        List<String> found = new ArrayList<>();
        child(build, "plugins").stream().flatMap(plugins -> children(plugins, "plugin").stream())
                .filter(plugin -> child(plugin, "artifactId").map(Element::getTextContent).map(String::strip)
                        .filter(WAR_PLUGIN::equals).isPresent())
                .flatMap(plugin -> child(plugin, "configuration").stream())
                .forEach(configuration -> {
                    child(configuration, "warSourceDirectory").map(Element::getTextContent).map(String::strip)
                            .ifPresent(found::add);
                    found.addAll(directories(configuration, "webResources", "resource"));
                });
        return found;
    }

    /** Returns the directory with the POM: the nearest one above the build directory or the sources. */
    private Path moduleDirectory(Path buildDirectory, Path sources) {
        for (Path start : List.of(buildDirectory, sources)) {
            for (Path dir = start; dir != null && dir.startsWith(app); dir = dir.getParent()) {
                if (Files.isRegularFile(dir.resolve("pom.xml"))) {
                    return dir;
                }
            }
        }
        throw new AnalysisException("no pom.xml above " + buildDirectory);
    }

    /** Returns the version of every plugin of the build. */
    private static SortedMap<String, String> plugins(Element build) {
        SortedMap<String, String> versions = new TreeMap<>();
        child(build, "plugins").ifPresent(plugins -> {
            for (Element plugin : children(plugins, "plugin")) {
                String group = child(plugin, "groupId").map(Element::getTextContent).map(String::strip)
                        .orElse("org.apache.maven.plugins");
                child(plugin, "version").ifPresent(version ->
                        versions.put(group + ":" + text(plugin, "artifactId"), version.getTextContent().strip()));
            }
        });
        return versions;
    }

    /** Reads the dependency tree of a module and returns it as a flat list, in the order of the tree. */
    private List<Dependency> dependencies(Path directory) {
        Path file = directory.resolve(DEPENDENCY_TREE);
        if (!Files.isRegularFile(file)) {
            throw new AnalysisException("the build left no dependency tree for " + app.relativize(directory));
        }
        List<Dependency> found = new ArrayList<>();
        try {
            collect(json.readTree(Files.readAllBytes(file)), null, found);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return List.copyOf(found);
    }

    /** Adds the children of one node of the tree, and theirs. */
    private static void collect(JsonNode node, Coordinates parent, List<Dependency> found) {
        for (JsonNode child : node.path("children")) {
            Coordinates coordinates = new Coordinates(child.path("groupId").asString(),
                    child.path("artifactId").asString(), child.path("version").asString(),
                    child.path("type").asString(), child.path("classifier").asString());
            found.add(new Dependency(coordinates, child.path("scope").asString(), parent));
            collect(child, coordinates, found);
        }
    }

    /** Turns a path of the build into a path of the application here, and refuses one that points outside. */
    private Path inside(String buildPath) {
        return find(buildPath).orElseThrow(() ->
                new AnalysisException("a path of the effective POM is outside the application: " + buildPath));
    }

    /** Turns a path of the build into a path of the application here, if it is inside. */
    private Optional<Path> find(String buildPath) {
        if (!buildPath.equals(buildRoot) && !buildPath.startsWith(buildRoot + "/")) {
            return Optional.empty();
        }
        String relative = buildPath.substring(buildRoot.length()).replaceFirst("^/+", "");
        return Optional.of(app.resolve(relative).normalize()).filter(path -> path.startsWith(app));
    }

    /** Returns the text of a child that must exist. */
    private static String text(Element parent, String name) {
        return child(parent, name).map(Element::getTextContent).map(String::strip)
                .orElseThrow(() -> new AnalysisException("the effective POM has no " + name));
    }

    /** Returns the first child element with a name. */
    private static Optional<Element> child(Element parent, String name) {
        return children(parent, name).stream().findFirst();
    }

    /** Returns the child elements with a name. */
    private static List<Element> children(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name.equals(element.getLocalName())) {
                found.add(element);
            }
        }
        return found;
    }
}
