package io.github.rnachoc.migra.core.tools;

import io.github.rnachoc.migra.core.gate.Facts;
import io.github.rnachoc.migra.core.workflow.StepAttempt;
import io.github.rnachoc.migra.core.workflow.StepTools;
import io.temporal.activity.Activity;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Asks {@code core/step-runner.sh} for the work through files, as the tool server does (ADR 0010). This service has no
 * access to Docker. It can only ask for one attempt of one step, and the script on the host checks each request.
 * <pre>
 *   in/&lt;name&gt;.req      the request
 *   out/&lt;name&gt;.facts   the answer: one name and one number per line, written last
 * </pre>
 *
 * @author Ignacio Rodriguez Caro
 */
@Component
class JobDirectoryTools implements StepTools {

    private static final Pattern FACT = Pattern.compile("([a-z0-9_.]{1,64}) (-?\\d{1,15})");
    private static final int ANSWER_BYTES = 16 * 1024;

    private final Path directory;
    private final Duration pause;

    /** Spring passes the directory that both sides see, and how long to wait between two looks. */
    JobDirectoryTools(@Value("${migra.jobs-dir}") Path directory, @Value("${migra.jobs-pause:1s}") Duration pause) {
        this.directory = directory;
        this.pause = pause;
    }

    @Override
    public Facts run(StepAttempt attempt) {
        String name = "%s_%s_%d".formatted(attempt.run(), attempt.step(), attempt.attempt());
        Path answer = directory.resolve("out").resolve(name + ".facts");
        try {
            request(name, attempt);
            while (!Files.exists(answer)) {
                // Tells Temporal that this side is alive. It throws when the run was cancelled.
                Activity.getExecutionContext().heartbeat(null);
                Thread.sleep(pause);
            }
            return read(answer);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw Activity.wrap(e);
        }
    }

    /** Writes the request, unless a call before a restart did it. The move makes it appear complete. */
    private void request(String name, StepAttempt attempt) throws IOException {
        Path marker = directory.resolve("asked").resolve(name);
        Files.createDirectories(marker.getParent());
        Files.createDirectories(directory.resolve("in"));
        Files.createDirectories(directory.resolve("out"));
        if (Files.exists(marker)) {
            return;
        }
        Path draft = Files.writeString(directory.resolve("asked").resolve(name + ".tmp"), """
                run=%s
                target=%s
                step=%s
                attempt=%d
                base=%s
                java_before=%d
                java_after=%d
                """.formatted(attempt.run(), attempt.target(), attempt.step(), attempt.attempt(),
                attempt.base() == null ? "-" : attempt.base(), attempt.javaBefore(), attempt.javaAfter()));
        Files.move(draft, directory.resolve("in").resolve(name + ".req"), StandardCopyOption.ATOMIC_MOVE);
        Files.createFile(marker);
    }

    /** Reads an answer. Anything that is not a name and a number is an error, and the gate then sees no facts. */
    static Facts read(Path answer) throws IOException {
        if (Files.size(answer) > ANSWER_BYTES) {
            throw new IOException("the answer of the step runner is too long");
        }
        Map<String, Long> facts = new HashMap<>();
        for (String line : Files.readAllLines(answer)) {
            Matcher fact = FACT.matcher(line);
            if (!fact.matches() || facts.put(fact.group(1), Long.parseLong(fact.group(2))) != null) {
                throw new IOException("the step runner gave an answer with a line that is not a fact");
            }
        }
        return Facts.of(facts);
    }
}
