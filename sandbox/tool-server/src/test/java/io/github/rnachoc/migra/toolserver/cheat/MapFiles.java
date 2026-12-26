package io.github.rnachoc.migra.toolserver.cheat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A workspace in memory.
 *
 * @author Ignacio Rodriguez Caro
 */
record MapFiles(Map<String, String> files) implements ProjectFiles {

    /** Inspects changes in a workspace that also has the old content of the changed files, and returns the cheats. */
    static Set<CheatType> typesFound(Map<String, String> others, FileChange... changes) {
        Map<String, String> files = new HashMap<>(others);
        for (FileChange change : changes) {
            if (change.before() != null) {
                files.put(change.path(), change.before());
            }
        }
        return new CheatDetector().inspect(List.of(changes), new MapFiles(files)).stream()
                .map(CheatFinding::type)
                .collect(Collectors.toSet());
    }

    /** Lists the paths of the map. */
    @Override
    public Set<String> paths() {
        return files.keySet();
    }

    /** Reads a file of the map. */
    @Override
    public Optional<String> read(String path) {
        return Optional.ofNullable(files.get(path));
    }
}
