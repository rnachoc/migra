package snippets;

import java.util.Properties;

/** Trap 3: a javax class name kept in a properties file. Import rewrites do not touch it. */
public final class T03JavaxByName {

    private T03JavaxByName() {
    }

    public static Class<?> auditAnnotation(Properties config) throws ClassNotFoundException {
        return Class.forName(config.getProperty("audit.annotation"));
    }
}
