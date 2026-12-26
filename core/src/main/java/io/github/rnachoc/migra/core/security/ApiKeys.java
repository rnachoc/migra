package io.github.rnachoc.migra.core.security;

import io.github.rnachoc.migra.core.audit.Sha256;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The API keys that this service accepts. It only knows their hashes. A plain SHA-256 is enough because
 * {@code scripts/new-api-key.sh} makes keys of 256 random bits, which nobody can guess from a hash.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ApiKeys {

    private static final Pattern ENTRY = Pattern.compile("([a-z0-9-]{1,40}):(VIEWER|OPERATOR):([0-9a-f]{64})");

    private final List<Owner> owners;

    /**
     * Someone with a key.
     *
     * @param name   name for the audit log
     * @param role   what the key allows
     * @param sha256 hash of the key
     */
    record Owner(String name, Role role, String sha256) {
    }

    /** Creates the list. */
    private ApiKeys(List<Owner> owners) {
        this.owners = List.copyOf(owners);
    }

    /** Reads entries such as {@code console:VIEWER:<hash>}. A wrong entry stops the service at its start. */
    static ApiKeys parse(List<String> entries) {
        Set<String> names = new HashSet<>();
        return new ApiKeys(entries.stream().filter(entry -> !entry.isBlank()).map(entry -> {
            Matcher matcher = ENTRY.matcher(entry.strip());
            if (!matcher.matches() || !names.add(matcher.group(1))) {
                throw new IllegalArgumentException(
                        "an entry of migra.api-keys is not <name>:<VIEWER|OPERATOR>:<sha256>, or its name is repeated");
            }
            return new Owner(matcher.group(1), Role.valueOf(matcher.group(2)), matcher.group(3));
        }).toList());
    }

    /** Returns the owner of a key. It compares with every hash, so the time does not depend on the match. */
    Optional<Owner> find(String key) {
        byte[] hash = Sha256.hex(key).getBytes(StandardCharsets.US_ASCII);
        Owner found = null;
        for (Owner owner : owners) {
            if (MessageDigest.isEqual(hash, owner.sha256().getBytes(StandardCharsets.US_ASCII))) {
                found = owner;
            }
        }
        return Optional.ofNullable(found);
    }
}
