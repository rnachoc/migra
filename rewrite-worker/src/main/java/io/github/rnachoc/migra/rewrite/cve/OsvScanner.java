package io.github.rnachoc.migra.rewrite.cve;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Speaks the files of OSV-Scanner: the list of packages it reads and the report it writes. The scanner itself runs in a
 * container of its own, without network.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class OsvScanner {

    private static final List<String> SEVERITIES = List.of("CRITICAL", "HIGH", "MODERATE", "LOW", "UNKNOWN");

    private final JsonMapper json = JsonMapper.builder().build();

    /** Writes the list of packages, in the scanner's own format ({@code osv-scanner.json}). */
    public void writePackages(Path file, Collection<Coordinates> artifacts) {
        TreeSet<String> names = new TreeSet<>();
        artifacts.forEach(artifact -> names.add(artifact.key() + ":" + artifact.version()));
        List<Map<String, Map<String, String>>> packages = new ArrayList<>();
        for (String name : names) {
            int version = name.lastIndexOf(':');
            packages.add(Map.of("package", Map.of("name", name.substring(0, version),
                    "version", name.substring(version + 1), "ecosystem", "Maven")));
        }
        try {
            Files.write(file, json.writeValueAsBytes(
                    Map.of("results", List.of(Map.of("packages", packages)))));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads the report of the scanner. */
    public Advisories readReport(Path file, String database) {
        JsonNode results;
        try {
            results = json.readTree(Files.readAllBytes(file)).path("results");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!results.isArray()) {
            throw new AnalysisException("not a report of OSV-Scanner: " + file.getFileName());
        }
        Map<String, Advisories.Advisory> found = new TreeMap<>();
        for (JsonNode result : results) {
            for (JsonNode scanned : result.path("packages")) {
                String library = scanned.path("package").path("name").asString() + ":"
                        + scanned.path("package").path("version").asString();
                for (JsonNode group : scanned.path("groups")) {
                    Advisories.Advisory advisory = advisory(group, scanned.path("vulnerabilities"), library);
                    found.merge(advisory.id(), advisory, OsvScanner::join);
                }
            }
        }
        Map<String, Long> bySeverity = new LinkedHashMap<>();
        for (String severity : SEVERITIES) {
            bySeverity.put(severity,
                    found.values().stream().filter(advisory -> advisory.severity().equals(severity)).count());
        }
        return new Advisories(database, bySeverity, List.copyOf(found.values()));
    }

    /** Reads one group, which joins the entries of the database that are the same vulnerability. */
    private static Advisories.Advisory advisory(JsonNode group, JsonNode vulnerabilities, String library) {
        TreeSet<String> ids = new TreeSet<>();
        group.path("ids").forEach(id -> ids.add(id.asString()));
        String id = ids.first();
        TreeSet<String> aliases = new TreeSet<>(ids);
        group.path("aliases").forEach(alias -> aliases.add(alias.asString()));
        aliases.remove(id);
        String severity = "UNKNOWN";
        for (JsonNode vulnerability : vulnerabilities) {
            String name = vulnerability.path("database_specific").path("severity").asString("UNKNOWN");
            if (ids.contains(vulnerability.path("id").asString()) && SEVERITIES.contains(name)
                    && SEVERITIES.indexOf(name) < SEVERITIES.indexOf(severity)) {
                severity = name;
            }
        }
        return new Advisories.Advisory(id, List.copyOf(aliases), severity, group.path("max_severity").asString(""),
                List.of(library));
    }

    /** Joins the same vulnerability of two libraries. */
    private static Advisories.Advisory join(Advisories.Advisory left, Advisories.Advisory right) {
        TreeSet<String> libraries = new TreeSet<>(left.libraries());
        libraries.addAll(right.libraries());
        return new Advisories.Advisory(left.id(), left.aliases(), left.severity(), left.score(),
                List.copyOf(libraries));
    }
}
