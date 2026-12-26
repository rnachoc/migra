package snippets;

import java.util.Properties;

/**
 * Trap 3: a javax class name kept in a properties file. Import rewrites do not touch it.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class T03JavaxByName {

    /** There are no instances: every method is static. */
    private T03JavaxByName() {
    }

    /** Loads the class that the configuration names. */
    public static Class<?> auditAnnotation(Properties config) throws ClassNotFoundException {
        return Class.forName(config.getProperty("audit.annotation"));
    }
}
