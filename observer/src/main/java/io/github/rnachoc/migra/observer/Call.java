package io.github.rnachoc.migra.observer;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * One call to a method of the application, that this JVM can do and that a test can repeat. It never changes.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Call {

    private final Class<?> owner;
    private final Method method;
    private final boolean data;
    private final List<Argument> arguments;

    /**
     * Creates a call.
     *
     * @param method the method, or {@code null} to look at a filled object without calling anything
     */
    Call(Class<?> owner, Method method, boolean data, List<Argument> arguments) {
        this.owner = owner;
        this.method = method;
        this.data = data;
        this.arguments = Collections.unmodifiableList(new ArrayList<Argument>(arguments));
    }

    /** Returns the arguments in their order. */
    List<Argument> arguments() {
        return arguments;
    }

    /** Returns the same call with another value in one place of one argument. */
    Call with(int index, String slot, Object value) {
        List<Argument> changed = new ArrayList<Argument>(arguments);
        changed.set(index, changed.get(index).with(slot, value));
        return new Call(owner, method, data, changed);
    }

    /** Does the call and describes what happens, in the same way as a test does it. */
    String outcome(final Observed observed) {
        if (method != null && method.getReturnType() == void.class) {
            return observed.outcome(new Observed.Action() {
                /** Does the call. */
                @Override
                public void run() {
                    invoke(observed);
                }
            });
        }
        return observed.outcome(new Callable<Object>() {
            /** Does the call and gives back its result. */
            @Override
            public Object call() {
                return invoke(observed);
            }
        });
    }

    /** Makes the object and the arguments and calls the method. */
    private Object invoke(Observed observed) {
        if (method == null) {
            return observed.bean(owner);
        }
        Object target = Modifier.isStatic(method.getModifiers()) ? null
                : Argument.isBean(owner, observed) ? observed.bean(owner) : observed.create(owner, data);
        Object[] values = new Object[arguments.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = arguments.get(i).make(observed);
        }
        return Observed.invoke(method, target, values);
    }

    /** Writes the Java code of the call. */
    String code(Observed observed, Imports imports) {
        if (method == null) {
            return "observed.bean(" + owner.getSimpleName() + ".class)";
        }
        StringBuilder code = new StringBuilder();
        if (Modifier.isStatic(method.getModifiers())) {
            code.append(owner.getSimpleName());
        } else if (Argument.isBean(owner, observed)) {
            code.append("observed.bean(").append(owner.getSimpleName()).append(".class)");
        } else {
            code.append("observed.create(").append(owner.getSimpleName()).append(".class, Observed.")
                    .append(data ? "FILLED" : "EMPTY").append(")");
        }
        code.append("\n                        .").append(method.getName()).append('(');
        for (int i = 0; i < arguments.size(); i++) {
            code.append(i == 0 ? "" : ", ").append(arguments.get(i).code(imports));
        }
        return code.append(')').toString();
    }
}
