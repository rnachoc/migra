package io.github.rnachoc.migra.observer;

import java.security.Permission;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Does calls to the application and only gives back an outcome that a test can expect again. It survives a call that
 * never ends and one that stops the JVM.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Runner {

    private static final int MAX_OUTCOME = 4000;
    /** The end of the text of an object without a description, which has its address. */
    private static final Pattern ADDRESS = Pattern.compile("@[0-9a-f]{4,8}\\b");

    private final String packageName;
    private final long timeoutMillis;
    private final AtomicBoolean touchedJvm = new AtomicBoolean();
    private final AtomicBoolean finished = new AtomicBoolean();
    private final ExecutorService threads = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "observer");
        thread.setDaemon(true);
        return thread;
    });

    /** Creates a runner for the application in a package. */
    Runner(String packageName, long timeoutMillis) {
        this.packageName = packageName;
        this.timeoutMillis = timeoutMillis;
    }

    /** Stops every call that would end the JVM or change its security, until {@link #finish()}. */
    void guard() {
        System.setSecurityManager(new SecurityManager() {
            /** Refuses the two permissions that would break the runner and remembers it. */
            @Override
            public void checkPermission(Permission permission) {
                boolean dangerous = permission.getName().startsWith("exitVM")
                        || permission.getName().equals("setSecurityManager");
                if (dangerous && !finished.get()) {
                    touchedJvm.set(true);
                    throw new SecurityException("refused by the observer: " + permission.getName());
                }
            }

            /** Checks a permission in the same way when it comes with a context. */
            @Override
            public void checkPermission(Permission permission, Object context) {
                checkPermission(permission);
            }
        });
    }

    /** Lets the JVM end again. */
    void finish() {
        finished.set(true);
    }

    /** Returns the outcome of a call, or {@code null} if a test could not expect the same again. */
    String outcome(Call call) {
        touchedJvm.set(false);
        String first = once(call);
        boolean usable = first != null && first.length() <= MAX_OUTCOME && !ADDRESS.matcher(first).find()
                && first.equals(once(call));
        return usable && !touchedJvm.get() ? first : null;
    }

    /** Does a call with a time limit. */
    private String once(Call call) {
        try {
            return threads.submit(() -> call.outcome(new Observed(packageName))).get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof LinkageError) {
                return null;
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
