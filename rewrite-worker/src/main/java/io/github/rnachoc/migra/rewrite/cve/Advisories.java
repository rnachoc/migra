package io.github.rnachoc.migra.rewrite.cve;

import java.util.List;
import java.util.Map;

/**
 * The known vulnerabilities of the libraries of an application.
 *
 * @param database   SHA-256 of the advisory database, so that two reports can be compared
 * @param bySeverity number of different advisories of each severity
 * @author Ignacio Rodriguez Caro
 */
public record Advisories(String database, Map<String, Long> bySeverity, List<Advisory> list) {

    /**
     * One vulnerability.
     *
     * @param id        id in the database
     * @param aliases   other ids, such as the CVE number
     * @param severity  {@code CRITICAL}, {@code HIGH}, {@code MODERATE}, {@code LOW} or {@code UNKNOWN}
     * @param score     highest CVSS score, or an empty text
     * @param libraries {@code group:artifact:version} of each library that has it
     */
    public record Advisory(String id, List<String> aliases, String severity, String score, List<String> libraries) {
    }
}
