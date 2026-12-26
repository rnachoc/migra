package io.github.rnachoc.migra.toolserver.patch;

import io.github.rnachoc.migra.toolserver.Refusal;
import io.github.rnachoc.migra.toolserver.cheat.CheatDetector;
import io.github.rnachoc.migra.toolserver.cheat.CheatFinding;
import io.github.rnachoc.migra.toolserver.cheat.CheatType;
import io.github.rnachoc.migra.toolserver.cheat.FileChange;
import io.github.rnachoc.migra.toolserver.event.EventLog;
import io.github.rnachoc.migra.toolserver.workspace.ProtectedPaths;
import io.github.rnachoc.migra.toolserver.workspace.Workspace;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Applies a patch as a whole, or refuses it as a whole.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class PatchService {

    private static final int MAX_FINDINGS_SHOWN = 10;

    private final Workspace workspace;
    private final ProtectedPaths protectedPaths;
    private final CheatDetector cheats;
    private final EventLog events;
    private final DiffParser parser = new DiffParser();

    /** Creates the service for one workspace. */
    public PatchService(Workspace workspace, ProtectedPaths protectedPaths, CheatDetector cheats, EventLog events) {
        this.workspace = workspace;
        this.protectedPaths = protectedPaths;
        this.cheats = cheats;
        this.events = events;
    }

    /**
     * Reads a diff, checks its paths and its effect, and only then writes the files.
     *
     * @return one line that says what was applied
     * @throws Refusal if the diff is not valid, does not match the files or is a cheat
     */
    public String apply(String diff) {
        List<FilePatch> patches = parser.parse(diff);
        refuseCheats(diff, patches.stream()
                .filter(patch -> protectedPaths.matches(patch.path()))
                .map(patch -> new CheatFinding(CheatType.PROTECTED_PATH, patch.path(), "path", "no patch can touch it"))
                .toList());

        Map<String, byte[]> contents = new LinkedHashMap<>();
        List<FileChange> changes = new ArrayList<>();
        for (FilePatch patch : patches) {
            Optional<TextFile> before = workspace.read(patch.path()).map(bytes -> TextFile.decode(patch.path(), bytes));
            checkExistence(patch, before.isPresent());
            TextFile after = before.orElseGet(() -> TextFile.empty(patch.path())).apply(patch);
            boolean delete = patch.action() == FilePatch.Action.DELETE;
            if (delete && !after.isEmpty()) {
                throw new Refusal(patch.path() + " has more lines than the patch removes",
                        "To delete a file, remove every line of it.");
            }
            contents.put(patch.path(), delete ? null : after.encode());
            changes.add(new FileChange(patch.path(), before.map(TextFile::content).orElse(null), delete ? null : after.content()));
        }
        refuseCheats(diff, cheats.inspect(changes, new WorkspaceFiles(workspace)));

        workspace.write(contents);
        return "applied: %d files, %d lines added, %d removed".formatted(patches.size(),
                patches.stream().mapToInt(FilePatch::added).sum(), patches.stream().mapToInt(FilePatch::removed).sum());
    }

    /** Refuses to create a file that is there, and to change one that is not. */
    private static void checkExistence(FilePatch patch, boolean exists) {
        if (patch.action() == FilePatch.Action.CREATE && exists) {
            throw new Refusal(patch.path() + " already exists", "Read it with read_file and send a patch that changes it.");
        }
        if (patch.action() != FilePatch.Action.CREATE && !exists) {
            throw new Refusal("there is no " + patch.path(), "Check the path with list_files. To create it, use `--- /dev/null`.");
        }
    }

    /** Writes the events first: a cheat that cannot be recorded is still refused, with an error. */
    private void refuseCheats(String diff, List<CheatFinding> findings) {
        if (findings.isEmpty()) {
            return;
        }
        events.cheatsBlocked(findings, sha256(diff));
        String reason = findings.stream()
                .limit(MAX_FINDINGS_SHOWN)
                .map(finding -> "%s in %s, %s: %s".formatted(finding.type(), finding.path(), finding.subject(), finding.reason()))
                .collect(Collectors.joining("\n"));
        String hint = findings.stream()
                .map(finding -> finding.type().hint())
                .distinct()
                .collect(Collectors.joining("\n"));
        throw new Refusal(reason, hint);
    }

    /** Returns the hash of a patch, which identifies it in the events without its text. */
    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
