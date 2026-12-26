package io.github.rnachoc.migra.observer;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Proposes characterization tests for a legacy application without a model. It runs inside the JVM of the application, calls
 * its public methods and writes down what they do. Other code decides later which tests are worth keeping.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Proposer {

    private static final long TIMEOUT_MILLIS = 5000;

    private final String packageName;
    private final String scope;
    private final Runner runner;
    private final List<String> skipped = new ArrayList<String>();

    /** Creates a proposer for the classes in one package of the application, and in the packages inside it. */
    Proposer(String packageName, String scope, Runner runner) {
        this.packageName = packageName;
        this.scope = scope;
        this.runner = runner;
    }

    /**
     * Writes one test class for each class of the application that can be observed.
     *
     * @param arguments the package of the application, the package to look at, which can be the same one, the class
     *                  directories separated as in a class path, and the directory for the sources
     */
    public static void main(String[] arguments) throws IOException {
        if (arguments.length != 4) {
            System.err.println("usage: Proposer <package> <package to look at> <class directories> <output directory>");
            System.exit(2);
        }
        Runner runner = new Runner(arguments[0], TIMEOUT_MILLIS);
        runner.guard();
        Proposer proposer = new Proposer(arguments[0], arguments[1], runner);
        int written = proposer.propose(arguments[2].split(File.pathSeparator), Paths.get(arguments[3]));
        Files.write(Paths.get(arguments[3]).resolve("skipped.txt"), proposer.skipped, StandardCharsets.UTF_8);
        System.out.println("proposed " + written + " test classes, skipped " + proposer.skipped.size() + " methods or classes");
        runner.finish();
        // Threads of the application may still be there.
        System.exit(0);
    }

    /** Returns what could not be observed, each one with the reason. */
    List<String> skipped() {
        return Collections.unmodifiableList(skipped);
    }

    /** Writes the tests and returns how many classes have one. */
    int propose(String[] directories, Path output) throws IOException {
        int written = 0;
        for (String directory : directories) {
            for (String name : classNames(Paths.get(directory))) {
                TestWriter writer = observe(name);
                if (writer != null && !writer.isEmpty()) {
                    Path file = output.resolve(writer.path());
                    Files.createDirectories(file.getParent());
                    Files.write(file, writer.source().getBytes(StandardCharsets.UTF_8));
                    written++;
                }
            }
        }
        return written;
    }

    /** Returns the names of the classes of the application in a directory, without the ones inside other classes. */
    private List<String> classNames(Path directory) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.map(file -> directory.relativize(file).toString())
                    .filter(name -> name.endsWith(".class") && !name.contains("$"))
                    .map(name -> name.substring(0, name.length() - ".class".length()).replace(File.separatorChar, '.'))
                    .filter(name -> name.startsWith(scope + ".")).sorted().collect(Collectors.toList());
        }
    }

    /** Observes the public methods of a class. Returns {@code null} for a class that cannot be used from a test. */
    private TestWriter observe(String name) {
        Class<?> type;
        Method[] methods;
        try {
            type = Class.forName(name);
            methods = type.getDeclaredMethods();
        } catch (ClassNotFoundException | LinkageError e) {
            skipped.add(name + ": cannot be loaded, " + e.getClass().getSimpleName());
            return null;
        }
        if (!Modifier.isPublic(type.getModifiers()) || type.isInterface()) {
            return null;
        }
        TestWriter writer = new TestWriter(packageName, type);
        Arrays.sort(methods, Comparator.comparing(Method::getName).thenComparing(Method::toGenericString));
        if (Argument.isBean(type, new Observed(packageName))) {
            Call properties = new Call(type, null, Observed.EMPTY, Collections.<Argument>emptyList());
            Map<Call, String> cases = new CaseFinder(runner).find(properties);
            if (!cases.isEmpty()) {
                writer.add("recordsProperties", "Records the properties of a filled object.", cases);
            }
        }
        Map<String, Integer> names = new TreeMap<String, Integer>();
        for (Method method : methods) {
            if (isCandidate(type, method)) {
                String test = "records" + Character.toUpperCase(method.getName().charAt(0)) + method.getName().substring(1);
                int overload = names.merge(test, 1, Integer::sum);
                observe(writer, type, method, test + (overload == 1 ? "" : String.valueOf(overload)));
            }
        }
        return writer;
    }

    /** Says whether a test should call a method. The getters and setters of a filled object have a test of their own. */
    private boolean isCandidate(Class<?> type, Method method) {
        boolean usable = Modifier.isStatic(method.getModifiers())
                || (!Modifier.isAbstract(type.getModifiers()) && !type.isEnum() && type.getConstructors().length > 0);
        return usable && Modifier.isPublic(method.getModifiers()) && !method.isSynthetic() && !method.isBridge()
                && !"main".equals(method.getName()) && !Observed.setters(type).containsValue(method)
                && !(Argument.isBean(type, new Observed(packageName)) && Observed.isGetter(method));
    }

    /** Observes one method, with stand-ins that find nothing and with stand-ins that find something. */
    private void observe(TestWriter writer, Class<?> type, Method method, String name) {
        List<Argument> arguments = new ArrayList<Argument>();
        for (int i = 0; i < method.getParameterTypes().length; i++) {
            boolean equality = "equals".equals(method.getName()) && method.getParameterTypes()[i] == Object.class;
            Class<?> parameter = equality ? type : method.getParameterTypes()[i];
            Argument argument = Argument.of(parameter, method.getGenericParameterTypes()[i], i + 1, new Observed(packageName));
            if (argument == null) {
                skipped.add(type.getName() + "." + method.getName() + ": no value for " + parameter.getSimpleName());
                return;
            }
            arguments.add(argument);
        }
        Map<Call, String> empty = new CaseFinder(runner).find(new Call(type, method, Observed.EMPTY, arguments));
        Map<Call, String> filled = new CaseFinder(runner).find(new Call(type, method, Observed.FILLED, arguments));
        if (empty.isEmpty() && filled.isEmpty()) {
            skipped.add(type.getName() + "." + method.getName() + ": no outcome that a test can expect again");
            return;
        }
        if (!empty.isEmpty()) {
            writer.add(name, "Records " + method.getName() + ".", empty);
        }
        if (!filled.isEmpty() && !new ArrayList<String>(filled.values()).equals(new ArrayList<String>(empty.values()))) {
            writer.add(name + "WithData", "Records " + method.getName() + " when the other classes find something.", filled);
        }
    }
}
