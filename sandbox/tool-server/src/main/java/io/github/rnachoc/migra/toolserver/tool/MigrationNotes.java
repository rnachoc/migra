package io.github.rnachoc.migra.toolserver.tool;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.databind.json.JsonMapper;

/**
 * Curated notes about breaking changes, each with the official page it comes from.
 *
 * @author Ignacio Rodriguez Caro
 */
final class MigrationNotes {

    private static final String FILE = "/notes/migration-notes.json";

    private final Map<String, Note> notes;

    /** Keeps the notes by key. */
    private MigrationNotes(Map<String, Note> notes) {
        this.notes = notes;
    }

    /** One note: what changed, what to do, and the official pages that say so. */
    record Note(String key, String title, String text, List<String> sources) {}

    /** Reads the notes from the jar. Two notes with the same key are an error. */
    static MigrationNotes load() {
        try (InputStream file = MigrationNotes.class.getResourceAsStream(FILE)) {
            if (file == null) {
                throw new IllegalStateException(FILE + " is missing");
            }
            Note[] notes = JsonMapper.builder().build().readValue(file, Note[].class);
            return new MigrationNotes(Arrays.stream(notes).collect(Collectors.toMap(
                    Note::key, Function.identity(), (first, second) -> {
                        throw new IllegalStateException("two notes with the key " + first.key());
                    }, TreeMap::new)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Returns the keys in alphabetical order. */
    List<String> keys() {
        return List.copyOf(notes.keySet());
    }

    /** Returns the note with this key, if there is one. */
    Optional<Note> find(String key) {
        return Optional.ofNullable(notes.get(key));
    }
}
