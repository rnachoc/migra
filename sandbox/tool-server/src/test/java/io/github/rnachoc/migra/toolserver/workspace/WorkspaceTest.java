package io.github.rnachoc.migra.toolserver.workspace;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Files inside the workspace, and nothing outside it.
 *
 * @author Ignacio Rodriguez Caro
 */
class WorkspaceTest {

    @TempDir
    Path directory;

    private Path root;
    private Workspace workspace;

    /** Creates a project, with build output and git data in it and a secret file next to it. */
    @BeforeEach
    void createWorkspace() throws IOException {
        root = Files.createDirectory(directory.resolve("workspace"));
        write("pom.xml", "<project/>");
        write("app/src/main/java/Order.java", "class Order {\n    int total;\n}\n");
        write("app/target/classes/Order.class", "int total");
        write(".git/config", "int total");
        Files.writeString(directory.resolve("secret.txt"), "int total");
        workspace = new Workspace(root);
    }

    /** Writes a file below the root, past the checks of the workspace. */
    private void write(String path, String content) throws IOException {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "../secret.txt", "app/../../secret.txt", "/etc/passwd", "app//Order.java", "./pom.xml", "app/", "", " ",
        "pom.xml.", "pom.xml ", "app /x", "C:\\secret.txt", "pom~1.xml", "a\nb", "a\0b", "%2e%2e/secret.txt",
    })
    /** Paths that leave the workspace, or that some system would read in another way. */
    void refusesPathsThatAreNotPlainAndRelative(String path) {
        assertThrows(Refusal.class, () -> workspace.read(path));
        assertThrows(Refusal.class, () -> workspace.write(Map.of(path, new byte[0])));
    }

    /** A link can lead out of the workspace, for reading and for writing. */
    @Test
    void refusesSymlinksAnywhereInThePath() throws IOException {
        Files.createSymbolicLink(root.resolve("out.txt"), directory.resolve("secret.txt"));
        Files.createSymbolicLink(root.resolve("out"), directory);

        assertThrows(Refusal.class, () -> workspace.read("out.txt"));
        assertThrows(Refusal.class, () -> workspace.read("out/secret.txt"));
        assertThrows(Refusal.class, () -> workspace.write(Map.of("out/new.txt", new byte[] {1})));
        assertThrows(Refusal.class, () -> workspace.files("out"));
        assertFalse(Files.exists(directory.resolve("new.txt")));
        assertTrue(workspace.files("").stream().noneMatch(file -> file.startsWith("out")));
        assertTrue(workspace.search("total", "", 10).stream().noneMatch(match -> match.path().startsWith("out")));
    }

    /** On Windows and macOS it would be the same file, past the protected paths. */
    @Test
    void refusesANameThatDiffersOnlyInCase() {
        assertThrows(Refusal.class, () -> workspace.write(Map.of("POM.xml", new byte[0])));
        assertThrows(Refusal.class, () -> workspace.read("App/src/main/java/Order.java"));
    }

    /** Lists are sorted, and a directory that is hidden or missing is refused. */
    @Test
    void listsFilesWithoutBuildOutputAndGit() {
        assertEquals(List.of("app/src/main/java/Order.java", "pom.xml"), workspace.files(""));
        assertEquals(List.of("app/src/main/java/Order.java"), workspace.files("app/src"));
        assertThrows(Refusal.class, () -> workspace.files("missing"));
        assertThrows(Refusal.class, () -> workspace.files(".git"));
    }

    /** A missing file is an answer, and a directory is an error. */
    @Test
    void readsAFileAndSaysWhenItIsNotThere() {
        assertArrayEquals("<project/>".getBytes(), workspace.read("pom.xml").orElseThrow());
        assertTrue(workspace.read("app/none.txt").isEmpty());
        assertThrows(Refusal.class, () -> workspace.read("app"));
    }

    /** Such files exist in old projects. They are left out. */
    @Test
    void aNameWithAControlCharacterDoesNotStopASearch() throws IOException {
        write("app/Icon\r", "int total");
        assertEquals(1, workspace.search("total", "", 10).size());
        assertEquals(2, workspace.files("").size());
    }

    /** A file that a crash left behind is not used and not deleted. */
    @Test
    void aTemporaryFileOfAnotherProcessStaysAndDoesNotMatter() throws IOException {
        write("pom.xml.migra-tmp", "left behind");
        workspace.write(Map.of("pom.xml", "new".getBytes()));
        assertArrayEquals("new".getBytes(), workspace.read("pom.xml").orElseThrow());
        assertEquals("left behind", Files.readString(root.resolve("pom.xml.migra-tmp")));
        assertEquals(3, workspace.files("").size());
    }

    /** One byte over the limit. */
    @Test
    void refusesAFileThatIsTooLarge() throws IOException {
        Files.write(root.resolve("large.txt"), new byte[Workspace.MAX_FILE_BYTES + 1]);
        assertThrows(Refusal.class, () -> workspace.read("large.txt"));
    }

    /** The text is not a pattern, and the limit counts matches. */
    @Test
    void searchesTextAndSaysWhere() {
        assertEquals(List.of(new Workspace.Match("app/src/main/java/Order.java", 2, "int total;")),
                workspace.search("total", "", 10));
        assertEquals(List.of(), workspace.search("tot.l", "", 10));
        assertEquals(0, workspace.search("total", "", 0).size());
    }

    /** One write can create a file and delete another. */
    @Test
    void writesCreatesAndDeletes() {
        Map<String, byte[]> changes = new LinkedHashMap<>();
        changes.put("app/new/File.txt", "new".getBytes());
        changes.put("pom.xml", null);
        workspace.write(changes);

        assertArrayEquals("new".getBytes(), workspace.read("app/new/File.txt").orElseThrow());
        assertTrue(workspace.read("pom.xml").isEmpty());
        assertEquals(2, workspace.files("").size());
    }

    /** What was written before the failure is put back. */
    @Test
    void aWriteThatFailsHalfWayLeavesTheWorkspaceAsItWas() {
        Map<String, byte[]> changes = new LinkedHashMap<>();
        changes.put("app/src/main/java/Order.java", "changed".getBytes());
        // A file cannot be created below another file.
        changes.put("pom.xml/child", "x".getBytes());

        assertThrows(RuntimeException.class, () -> workspace.write(changes));

        assertTrue(new String(workspace.read("app/src/main/java/Order.java").orElseThrow()).startsWith("class Order"));
        assertEquals(2, workspace.files("").size());
    }
}
