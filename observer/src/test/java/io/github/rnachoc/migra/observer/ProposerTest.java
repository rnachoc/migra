package io.github.rnachoc.migra.observer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.rnachoc.migra.observer.sample.Item;
import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import javax.tools.ToolProvider;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/**
 * Proposes tests for the sample classes, and compiles and runs them.
 *
 * @author Ignacio Rodriguez Caro
 */
public class ProposerTest {

    private static final String PACKAGE = Item.class.getPackage().getName();
    private static final String DIRECTORY = PACKAGE.replace('.', '/') + "/";

    /** The proposed sources and their classes. */
    @ClassRule
    public static final TemporaryFolder FOLDER = new TemporaryFolder();

    private static SecurityManager previous;
    private static Proposer proposer;
    private static int written;
    private static String service;

    /** Proposes the tests once for all the checks. */
    @BeforeClass
    public static void propose() throws IOException, URISyntaxException {
        previous = System.getSecurityManager();
        Runner runner = new Runner(PACKAGE, 300);
        runner.guard();
        proposer = new Proposer(PACKAGE, PACKAGE, runner);
        Path classes = Paths.get(Item.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        written = proposer.propose(new String[] {classes.toString()}, FOLDER.getRoot().toPath());
        runner.finish();
        service = source("ItemServiceCharacterizationTest");
    }

    /** Removes the guard of the runner. */
    @AfterClass
    public static void restore() {
        System.setSecurityManager(previous);
    }

    /** Reads a proposed source. */
    private static String source(String name) throws IOException {
        return new String(Files.readAllBytes(FOLDER.getRoot().toPath().resolve(DIRECTORY + name + ".java")),
                StandardCharsets.UTF_8);
    }

    /** Checks that the test of the service has a text. */
    private static void assertProposed(String text) {
        assertTrue(text + " is not in\n" + service, service.contains(text));
    }

    /** Proposes tests that compile and pass. */
    @Test
    public void proposesTestsThatPass() throws IOException {
        assertEquals(2, written);
        String[] arguments = {"-proc:none", "-nowarn", "-cp", System.getProperty("java.class.path"), "-d",
            FOLDER.getRoot().getPath(), FOLDER.getRoot().toPath().resolve(DIRECTORY + "ItemCharacterizationTest.java").toString(),
            FOLDER.getRoot().toPath().resolve(DIRECTORY + "ItemServiceCharacterizationTest.java").toString()};
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, arguments));

        Path names = FOLDER.newFile("names.txt").toPath();
        Files.write(names, Arrays.asList(PACKAGE + ".ItemCharacterizationTest", PACKAGE + ".ItemServiceCharacterizationTest"));
        Path results = FOLDER.getRoot().toPath().resolve("results.tsv");
        try {
            Process process = new ProcessBuilder(System.getProperty("java.home") + "/bin/java", "-cp",
                    FOLDER.getRoot() + File.pathSeparator + System.getProperty("java.class.path"),
                    TestRunner.class.getName(), names.toString(), results.toString(), "1").inheritIO().start();
            assertEquals(0, process.waitFor());
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        List<String> lines = Files.readAllLines(results);
        assertEquals(lines.toString(), 2, lines.stream().filter(line -> line.contains("\tpassed\t")).count());
    }

    /** Finds the length where a text becomes too long, and keeps both sides. */
    @Test
    public void findsALimit() {
        assertProposed("\"code\", Observed.letters(12)");
        assertProposed("\"code\", Observed.letters(13)");
        assertProposed("throws IllegalArgumentException: code is too long");
        assertProposed("throws IllegalArgumentException: code is required");
    }

    /** A failure without a message comes from a library, so its test does not ask for one. */
    @Test
    public void asksOnlyForTheNameOfAFailureInALibrary() {
        assertProposed("\"throws NullPointerException\",\n                observed.failure(() ->");
        assertProposed("code is required\",\n                observed.outcome(() ->");
    }

    /** Finds a value that a method accepts. */
    @Test
    public void repairsTheTypicalArguments() {
        assertProposed("assertEquals(\"'2024'\"");
    }

    /** Shows what the method asks and what it changes. */
    @Test
    public void recordsEffects() {
        assertProposed("after [ItemDao.save(Item{active=true");
        assertProposed("Item{active=false");
        assertProposed("Observed.stream(\"\")");
    }

    /** Leaves out what a test could not expect again, and says why. */
    @Test
    public void skipsWhatCannotBeRepeated() {
        String prefix = PACKAGE + ".ItemService.";
        String reason = ": no outcome that a test can expect again";
        assertEquals(Arrays.asList(prefix + "address" + reason, prefix + "hang" + reason, prefix + "load" + reason,
                prefix + "read: no value for Map", prefix + "stop" + reason, prefix + "unstable" + reason), proposer.skipped());
        assertFalse(service, service.contains("hidden"));
    }

    /** Observes a method without the flag that ends the process. */
    @Test
    public void avoidsAHarmfulFlag() {
        assertProposed(".run(false)");
        assertFalse(service, service.contains(".run(true)"));
    }

    /** Records the properties and the equality of an object with properties, and not each getter. */
    @Test
    public void recordsAnObjectWithProperties() throws IOException {
        String item = source("ItemCharacterizationTest");

        assertTrue(item, item.contains("observed.outcome(() -> observed.bean(Item.class))"));
        assertTrue(item, item.contains("public void recordsEquals()"));
        assertFalse(item, item.contains("getCode"));
    }
}
