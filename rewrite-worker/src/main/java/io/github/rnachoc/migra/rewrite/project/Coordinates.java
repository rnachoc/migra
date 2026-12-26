package io.github.rnachoc.migra.rewrite.project;

import com.fasterxml.jackson.annotation.JsonValue;
import java.nio.file.Path;

/**
 * The coordinates of one artifact in a Maven repository. The classifier is empty when there is none.
 *
 * @author Ignacio Rodriguez Caro
 */
public record Coordinates(String groupId, String artifactId, String version, String type, String classifier)
        implements Comparable<Coordinates> {

    /** Returns {@code group:artifact}, the name advisories and rules use. */
    public String key() {
        return groupId + ":" + artifactId;
    }

    /** Returns where the file of this artifact lies in a repository. */
    public Path pathIn(Path repository) {
        String suffix = classifier.isEmpty() ? "" : "-" + classifier;
        return repository.resolve(groupId.replace('.', '/')).resolve(artifactId).resolve(version)
                .resolve(artifactId + "-" + version + suffix + "." + extension());
    }

    /** Returns the file extension of the type. Types such as {@code test-jar} are jar files too. */
    private String extension() {
        return switch (type) {
            case "test-jar", "ejb", "maven-plugin", "bundle" -> "jar";
            default -> type;
        };
    }

    /** Orders by the text form, so that every list of the report has one order. */
    @Override
    public int compareTo(Coordinates other) {
        return toString().compareTo(other.toString());
    }

    /** Returns {@code group:artifact:version}, with the classifier and an unusual type at the end. */
    @Override
    @JsonValue
    public String toString() {
        return key() + ":" + version + (classifier.isEmpty() ? "" : ":" + classifier)
                + ("jar".equals(type) ? "" : "@" + type);
    }
}
