package io.github.rnachoc.migra.verifier.traffic;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The users of the application under test and their passwords, which stay in memory.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Users {

    private final Map<String, String> passwords;

    /** Keeps the passwords by name. */
    private Users(Map<String, String> passwords) {
        this.passwords = passwords;
    }

    /** Returns no users, for an application without a login. */
    public static Users none() {
        return new Users(Map.of());
    }

    /** Reads lines {@code name=password,AUTHORITY...}, the format of the user service of Spring Security. */
    public static Users read(Path file) {
        Map<String, String> passwords = new LinkedHashMap<>();
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.ISO_8859_1)) {
                String entry = line.strip();
                if (entry.isEmpty() || entry.startsWith("#") || entry.startsWith("!")) {
                    continue;
                }
                int equals = entry.indexOf('=');
                if (equals < 1) {
                    // The line can hold a password, so the message does not repeat it.
                    throw new VerifierException(file.getFileName() + " has a line that is not name=password");
                }
                passwords.put(entry.substring(0, equals).strip(), entry.substring(equals + 1).split(",", 2)[0].strip());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new Users(passwords);
    }

    /** Returns the names in the order of the file. */
    public List<String> names() {
        return List.copyOf(passwords.keySet());
    }

    /** Returns the value of {@code Authorization} for a user. */
    String authorization(String name) {
        String password = passwords.get(name);
        if (password == null) {
            throw new VerifierException("a request needs the user " + name + ", who is not in the file of users");
        }
        return "Basic " + Base64.getEncoder().encodeToString((name + ":" + password).getBytes(StandardCharsets.UTF_8));
    }
}
