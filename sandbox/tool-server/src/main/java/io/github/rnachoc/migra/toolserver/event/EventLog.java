package io.github.rnachoc.migra.toolserver.event;

import io.github.rnachoc.migra.toolserver.cheat.CheatFinding;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * The file of blocked cheats, one JSON object per line, only ever added to. It names files, classes and methods and has
 * a hash of the patch, but never source code.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class EventLog {

    private final Path file;
    private final String step;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    /** Creates a log for one step. The file is created with the first event. */
    public EventLog(Path file, String step, Clock clock) {
        this.file = file;
        this.step = step;
        this.clock = clock;
    }

    /** Adds one line for each finding of a patch and waits until they are on the disk. */
    public void cheatsBlocked(List<CheatFinding> findings, String patchSha256) {
        String time = clock.instant().truncatedTo(ChronoUnit.MILLIS).toString();
        StringBuilder lines = new StringBuilder();
        for (CheatFinding finding : findings) {
            Map<String, String> event = new LinkedHashMap<>();
            event.put("time", time);
            event.put("event", "CHEAT_ATTEMPT_BLOCKED");
            event.put("step", step);
            event.put("type", finding.type().name());
            event.put("path", finding.path());
            event.put("subject", finding.subject());
            event.put("patchSha256", patchSha256);
            lines.append(json.writeValueAsString(event)).append('\n');
        }
        try {
            Files.writeString(file, lines, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.SYNC);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
