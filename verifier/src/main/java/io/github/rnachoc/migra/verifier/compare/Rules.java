package io.github.rnachoc.migra.verifier.compare;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * What counts as the same answer. A person writes it in YAML, in a protected path: the agent cannot change it.
 *
 * @param headers names of the headers that are compared, in lower case
 * @author Ignacio Rodriguez Caro
 */
public record Rules(Set<String> headers, List<Rule> rules) {

    /** The headers that a client uses. A change in another one is in the report and does not count as a difference. */
    private static final Set<String> DEFAULT_HEADERS = Set.of("allow", "cache-control", "content-disposition",
            "content-encoding", "content-type", "location", "set-cookie", "www-authenticate");

    /** The whole file. */
    private record Content(List<String> headers, List<Entry> rules) {
    }

    /** One rule of the file. */
    private record Entry(String name, String why, String request, Integer status, String json, String action,
                         String text, String replace) {
    }

    /** Reads the rules. A key that nobody knows is an error, because a rule with a typo would do nothing. */
    public static Rules read(Path file) {
        try {
            Content content = YAMLMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()
                    .readValue(Files.readAllBytes(file), Content.class);
            if (content == null || content.rules() == null) {
                throw new VerifierException(file.getFileName() + " has no list of rules");
            }
            return new Rules(content.headers() == null ? DEFAULT_HEADERS : content.headers().stream()
                    .map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()),
                    content.rules().stream().map(it -> Rule.of(it.name(), it.why(), it.request(), it.status(), it.json(),
                            it.action(), it.text(), it.replace())).toList());
        } catch (JacksonException e) {
            throw new VerifierException(file.getFileName() + " is not a list of rules: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new VerifierException("cannot read " + file, e);
        }
    }
}
