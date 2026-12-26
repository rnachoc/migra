package io.github.rnachoc.migra.rewrite.report;

import io.github.rnachoc.migra.rewrite.config.ConfigFile;
import io.github.rnachoc.migra.rewrite.cve.Advisories;
import io.github.rnachoc.migra.rewrite.finding.Finding;
import io.github.rnachoc.migra.rewrite.finding.PackageUse;
import java.util.List;

/**
 * Everything the analyzer found in one application.
 *
 * @param schema version of this format
 * @param java   the lowest Java release of its modules
 * @author Ignacio Rodriguez Caro
 */
public record Inventory(int schema, int java, List<ModuleReport> modules, List<PackageUse> packages,
                        List<Finding> findings, List<ConfigFile> configFiles, List<Library> libraries,
                        Advisories advisories, List<Skipped> skipped) {
}
