package io.github.rnachoc.migra.toolserver.workspace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The paths that no patch can touch.
 *
 * @author Ignacio Rodriguez Caro
 */
class ProtectedPathsTest {

    private final ProtectedPaths paths = ProtectedPaths.load();

    @ParameterizedTest
    @ValueSource(strings = {
        ".migra/gate.yaml",
        ".git/hooks/pre-commit",
        ".mvn/maven.config",
        "app/.mvn/jvm.config",
        "src/characterization/java/OrderCharacterizationTest.java",
        "app/src/characterization/resources/orders.json",
        "app/src/test/resources/golden/orders.json",
        "app/src/test/resources/orders.golden.json",
        "app/recordings/orders.http",
        "app/src/test/resources/junit-platform.properties",
        "app/src/test/resources/META-INF/services/org.junit.jupiter.api.extension.Extension",
        "app/src/test/resources/META-INF/services/org.junit.platform.launcher.PostDiscoveryFilter",
        "app/testng.xml",
        "app/target/classes/Order.class",
        // The file systems of Windows and macOS do not tell these apart.
        "App/SRC/Characterization/java/X.java",
        ".MVN/maven.config",
    })
    /** Characterization tests, recordings, configuration of the gate and of the test engines, and build output. */
    void theSafetyNet(String path) {
        assertTrue(paths.matches(path));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "pom.xml",
        "app/src/main/java/com/brisa/Order.java",
        "app/src/test/java/com/brisa/OrderTest.java",
        "app/src/main/java/com/brisa/golden.java",
        "app/src/main/resources/META-INF/persistence.xml",
        "app/src/main/java/com/brisa/targeting/Rule.java",
        "app/migra/x.txt",
    })
    /** Paths of the application, some of them with a name that looks like a protected one. */
    void theApplication(String path) {
        assertFalse(paths.matches(path));
    }
}
