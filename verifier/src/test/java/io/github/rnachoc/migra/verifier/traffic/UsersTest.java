package io.github.rnachoc.migra.verifier.traffic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests the file of users.
 *
 * @author Ignacio Rodriguez Caro
 */
class UsersTest {

    @TempDir
    private Path directory;

    /** Writes a file of users. */
    private Path file(String text) throws IOException {
        return Files.writeString(directory.resolve("users.properties"), text);
    }

    /** Keeps the order of the file and leaves out comments and empty lines. */
    @Test
    void readsTheNames() throws IOException {
        Users users = Users.read(file("# people\n\n! more\nboss=one,ROLE_ADMIN,ROLE_USER\n clerk = two,ROLE_USER\n"));

        assertEquals(List.of("boss", "clerk"), users.names());
        assertEquals("Basic Y2xlcms6dHdv", users.authorization("clerk"));
    }

    /** Fails for a user that is not in the file. */
    @Test
    void refusesAnUnknownUser() {
        assertThrows(VerifierException.class, () -> Users.none().authorization("nobody"));
    }

    /** Does not show a line that is wrong, because it can be a password. */
    @Test
    void doesNotRepeatAWrongLine() throws IOException {
        Path file = file("a-lonely-word\n");

        VerifierException error = assertThrows(VerifierException.class, () -> Users.read(file));

        assertFalse(error.getMessage().contains("lonely"));
    }
}
