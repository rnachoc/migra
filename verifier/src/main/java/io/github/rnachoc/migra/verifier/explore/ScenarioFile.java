package io.github.rnachoc.migra.verifier.explore;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.rnachoc.migra.verifier.VerifierException;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The requests that a person adds, in YAML, for the operations that the explorer cannot use by itself.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ScenarioFile {

    /** The whole file. */
    private record Content(List<Entry> requests) {
    }

    /**
     * One request of the file.
     *
     * @param bodyCharset how the body becomes bytes, for an application that does not read UTF-8
     */
    private record Entry(String why, String method, String path, String user, String accept,
                         @JsonProperty("content-type") String contentType, String body,
                         @JsonProperty("body-charset") String bodyCharset) {
    }

    /** Not meant to be created. */
    private ScenarioFile() {
    }

    /** Reads the requests of a file, in its order. */
    public static List<Request> read(Path file) {
        try {
            Content content = YAMLMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()
                    .readValue(Files.readAllBytes(file), Content.class);
            if (content == null || content.requests() == null) {
                throw new VerifierException(file.getFileName() + " has no list of requests");
            }
            return content.requests().stream().map(entry -> request(entry, file)).toList();
        } catch (JacksonException e) {
            throw new VerifierException(file.getFileName() + " is not a list of requests: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new VerifierException("cannot read " + file, e);
        }
    }

    /** Turns one entry into a request. */
    private static Request request(Entry entry, Path file) {
        if (entry.method() == null || entry.path() == null || !entry.path().startsWith("/") || entry.why() == null) {
            throw new VerifierException(file.getFileName() + ": a request needs why, method and a path that starts with /");
        }
        try {
            URI.create(entry.path());
        } catch (IllegalArgumentException e) {
            throw new VerifierException(file.getFileName() + ": not a valid path: " + entry.path(), e);
        }
        return new Request(null, entry.method(), entry.path(), entry.user(), entry.accept(), entry.contentType(),
                body(entry, file), entry.why());
    }

    /** Returns the content of a request as bytes in its charset. UTF-8 is the default. */
    private static Body body(Entry entry, Path file) {
        if (entry.body() == null) {
            return null;
        }
        try {
            return Body.of(entry.body().getBytes(entry.bodyCharset() == null ? "UTF-8" : entry.bodyCharset()));
        } catch (UnsupportedEncodingException e) {
            throw new VerifierException(file.getFileName() + " has an unknown charset: " + entry.bodyCharset(), e);
        }
    }
}
