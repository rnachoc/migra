package io.github.rnachoc.migra.rewrite.config;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One configuration file of the application.
 *
 * @param kind           what it configures, for example {@code spring-beans} or {@code web-app}
 * @param version        version in its root element, if it has one
 * @param namespaces     XML namespaces that the root element declares
 * @param libraryClasses classes of the libraries that it names. A new version of the library may not have them.
 * @param appClasses     number of names of classes of the application
 * @author Ignacio Rodriguez Caro
 */
public record ConfigFile(String module, boolean test, String file, String kind,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String version,
                         List<String> namespaces, List<String> libraryClasses, int appClasses) {
}
