package io.github.rnachoc.migra.toolserver.tool;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * The notes that `lookup_migration_note` gives to the agent.
 *
 * @author Ignacio Rodriguez Caro
 */
class MigrationNotesTest {

    /** Sites of the projects themselves. A blog post or a forum is not a source. */
    private static final Set<String> OFFICIAL = Set.of(
            "https://openjdk.org/jeps/",
            "https://docs.oracle.com/en/java/javase/",
            "https://github.com/spring-projects/",
            "https://github.com/hibernate/hibernate-orm/",
            "https://github.com/FasterXML/jackson/",
            "https://docs.spring.io/",
            "https://docs.junit.org/");

    /** Every note has a plain key, a title, a text of a few sentences and a source of the project itself. */
    @Test
    void everyNoteIsShortAndHasAnOfficialSource() {
        MigrationNotes notes = MigrationNotes.load();
        assertFalse(notes.keys().isEmpty());
        for (String key : notes.keys()) {
            MigrationNotes.Note note = notes.find(key).orElseThrow();
            assertTrue(key.matches("[a-z0-9-]{3,40}"), key);
            assertFalse(note.title().isBlank(), key);
            assertTrue(note.text().length() > 100 && note.text().length() < 1500, () -> key + " " + note.text().length());
            assertFalse(note.sources().isEmpty(), key);
            assertTrue(note.sources().stream().allMatch(source -> OFFICIAL.stream().anyMatch(source::startsWith)), key);
        }
    }
}
