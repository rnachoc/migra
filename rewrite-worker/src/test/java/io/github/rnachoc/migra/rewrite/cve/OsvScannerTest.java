package io.github.rnachoc.migra.rewrite.cve;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.Sources;
import io.github.rnachoc.migra.rewrite.project.Coordinates;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks the files that go to OSV-Scanner and come back from it.
 *
 * @author Ignacio Rodriguez Caro
 */
class OsvScannerTest {

    @TempDir
    private Path directory;

    /** The same library in two modules, or with another classifier, is asked for once. */
    @Test
    void writesEachPackageOnce() throws IOException {
        Path file = directory.resolve("packages.json");

        new OsvScanner().writePackages(file, List.of(new Coordinates("g", "b", "2", "jar", ""),
                new Coordinates("g", "b", "2", "jar", "tests"), new Coordinates("g", "b", "2", "jar", "")));

        String json = Files.readString(file);
        assertEquals(1, json.split("\"g:b\"", -1).length - 1);
        assertTrue(json.startsWith("{\"results\":[{\"packages\":[{\"package\":{"), json);
    }

    /** Entries of the database that are the same vulnerability become one, with its worst severity. */
    @Test
    void joinsAliasesAndLibraries() throws IOException {
        Path report = Sources.write(directory, "report.json", """
                {"results":[{"packages":[
                  {"package":{"name":"g:a","version":"1"},
                   "groups":[{"ids":["GHSA-2","GHSA-1"],"aliases":["CVE-1","GHSA-1"],"max_severity":"9.8"},
                             {"ids":["GHSA-3"],"aliases":[],"max_severity":""}],
                   "vulnerabilities":[{"id":"GHSA-1","database_specific":{"severity":"LOW"}},
                                      {"id":"GHSA-2","database_specific":{"severity":"CRITICAL"}},
                                      {"id":"GHSA-3","database_specific":{"severity":"NEW"}}]},
                  {"package":{"name":"g:b","version":"2"},
                   "groups":[{"ids":["GHSA-1","GHSA-2"],"aliases":["CVE-1"],"max_severity":"9.8"}],
                   "vulnerabilities":[{"id":"GHSA-1","database_specific":{"severity":"LOW"}},
                                      {"id":"GHSA-2","database_specific":{"severity":"CRITICAL"}}]}]}]}""");

        Advisories advisories = new OsvScanner().readReport(report, "abc");

        assertEquals(List.of(
                new Advisories.Advisory("GHSA-1", List.of("CVE-1", "GHSA-2"), "CRITICAL", "9.8", List.of("g:a:1", "g:b:2")),
                new Advisories.Advisory("GHSA-3", List.of(), "UNKNOWN", "", List.of("g:a:1"))), advisories.list());
        assertEquals(Map.of("CRITICAL", 1L, "HIGH", 0L, "MODERATE", 0L, "LOW", 0L, "UNKNOWN", 1L),
                advisories.bySeverity());
        assertEquals("abc", advisories.database());
    }

    /** A scan without findings is an empty list, and another file is not a clean scan. */
    @Test
    void tellsACleanScanFromNoScan() throws IOException {
        Path clean = Sources.write(directory, "clean.json", "{\"results\":[]}");
        Path other = Sources.write(directory, "other.json", "{}");

        assertEquals(List.of(), new OsvScanner().readReport(clean, "abc").list());
        assertThrows(AnalysisException.class, () -> new OsvScanner().readReport(other, "abc"));
    }
}
