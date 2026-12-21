package snippets;

import java.security.Permission;

/** Trap 14: a Security Manager that stops batch jobs from calling System.exit (JEP 486). */
public final class T14NoExit extends SecurityManager {

    @Override
    public void checkPermission(Permission perm) {
        boolean exit = perm instanceof RuntimePermission && perm.getName().startsWith("exitVM");
        if (exit && Thread.currentThread().getName().startsWith("brisa-job")) {
            throw new SecurityException("jobs may not stop the JVM");
        }
    }

    public static void install() {
        System.setSecurityManager(new T14NoExit());
    }

    public static void uninstall() {
        System.setSecurityManager(null);
    }
}
