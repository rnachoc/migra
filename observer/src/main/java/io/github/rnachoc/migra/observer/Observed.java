package io.github.rnachoc.migra.observer;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Proxy;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;

/**
 * Creates objects of an application and describes them as text. The characterization tests use it, so this file is copied
 * next to them. It only needs the JDK, and it works on every version from Java 8.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class Observed {

    /** The interfaces that a class needs, such as a DAO, find nothing. */
    public static final boolean EMPTY = false;
    /** The interfaces that a class needs find one filled object. */
    public static final boolean FILLED = true;

    private static final int MAX_DEPTH = 3;
    private static final int MAX_CAUSES = 1;
    /** Exceptions that the JVM makes. Their messages are not part of the application and change between versions. */
    private static final List<Class<? extends RuntimeException>> FROM_THE_JVM = Arrays.asList(NullPointerException.class,
            ClassCastException.class, IndexOutOfBoundsException.class, ArithmeticException.class,
            NegativeArraySizeException.class, ArrayStoreException.class);

    /** Something to do that gives nothing back. */
    public interface Action {

        /** Does it. */
        void run() throws Exception;
    }

    private final String packageName;
    /** What the code under test asked its stand-ins to do. */
    private final List<String> calls = Collections.synchronizedList(new ArrayList<String>());
    /** The filled objects that the test made. */
    private final List<Object> beans = new ArrayList<Object>();

    /**
     * Creates a helper for one application.
     *
     * @param packageName the package that has all the classes of the application
     */
    public Observed(String packageName) {
        this.packageName = packageName;
    }

    // ---- what a test calls

    /** Describes what a call gives back, or the exception that it throws, and the calls to the stand-ins. */
    public String outcome(Callable<?> call) {
        return describe(call, true);
    }

    /**
     * Describes a call like {@link #outcome(Callable)}, but of an exception it only gives the name. It is for a call that
     * failed inside a library: its next version, or the code that replaces it, may write another message.
     */
    public String failure(Callable<?> call) {
        return describe(call, false);
    }

    /** Describes a call that returns nothing, and of an exception only its name. */
    public String failure(Action action) {
        return failure(resultOf(action));
    }

    /** Makes a call and describes it, with or without the messages and the causes of an exception. */
    private String describe(Callable<?> call, boolean details) {
        calls.clear();
        beans.clear();
        String text;
        try {
            text = text(call.call(), 0);
        } catch (LinkageError failure) {
            // A class is missing, so this is a wrong class path and not something that the application does.
            throw failure;
        } catch (Throwable failure) {
            text = details ? describeFailure(failure) : "throws " + failure.getClass().getSimpleName();
        }
        synchronized (calls) {
            return calls.isEmpty() ? text : text + " after " + calls;
        }
    }

    /** Describes what a call that returns nothing does to its arguments and to the stand-ins. */
    public String outcome(Action action) {
        return outcome(resultOf(action));
    }

    /** Turns an action into a call that gives back what the action may have changed. */
    private Callable<Object> resultOf(final Action action) {
        return new Callable<Object>() {
            /** Runs the action and gives back the filled objects of the test, as they are afterwards. */
            @Override
            public Object call() throws Exception {
                action.run();
                return beans;
            }
        };
    }

    /** Says whether a class belongs to the application. */
    boolean isOwn(Class<?> type) {
        return type.getName().startsWith(packageName + ".");
    }

    // ---- objects

    /**
     * Creates an object with everything it needs. Classes of the application are created too, and interfaces get a
     * stand-in that finds nothing or one object.
     */
    public <T> T create(Class<T> type, boolean data) {
        return type.cast(create(type, data, 0));
    }

    /** Creates an object, with its arguments and its fields, down to a limit. */
    private Object create(Class<?> type, boolean data, int depth) {
        if (type.isInterface()) {
            return standIn(type, data);
        }
        if (depth > MAX_DEPTH || !isOwn(type) || Modifier.isAbstract(type.getModifiers()) || type.isEnum()) {
            return null;
        }
        Object created = construct(type, data, depth);
        for (Class<?> level = type; level != null && isOwn(level); level = level.getSuperclass()) {
            for (Field field : level.getDeclaredFields()) {
                inject(created, field, data, depth);
            }
        }
        return created;
    }

    /** Calls the public constructor with the fewest arguments. */
    private Object construct(Class<?> type, boolean data, int depth) {
        Constructor<?> best = null;
        for (Constructor<?> candidate : type.getConstructors()) {
            if (best == null || candidate.getParameterTypes().length < best.getParameterTypes().length) {
                best = candidate;
            }
        }
        if (best == null) {
            throw new IllegalArgumentException(type.getName() + " has no public constructor");
        }
        Class<?>[] types = best.getParameterTypes();
        Object[] arguments = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            arguments[i] = types[i].isPrimitive() ? zero(types[i]) : create(types[i], data, depth + 1);
        }
        return invoke(best, null, arguments);
    }

    /** Fills a field that is still empty and that another class of the application should be in. */
    private void inject(Object target, Field field, boolean data, int depth) {
        if (Modifier.isStatic(field.getModifiers()) || !isOwn(field.getType())) {
            return;
        }
        try {
            field.setAccessible(true);
            if (field.get(target) == null) {
                field.set(target, create(field.getType(), data, depth + 1));
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Creates an object with a typical and different value in each property that has a setter.
     *
     * @param changes names of properties, each one followed by the value it gets instead of the typical one
     */
    public <T> T bean(Class<T> type, Object... changes) {
        Object bean = bean(type, 0);
        for (int i = 0; i < changes.length; i += 2) {
            invoke(setters(type).get((String) changes[i]), bean, changes[i + 1]);
        }
        beans.add(bean);
        return type.cast(bean);
    }

    /** Returns a typical value of any type, such as a date. */
    public <T> T value(Class<T> type) {
        return type.cast(typical(type, "value", 1, 1));
    }

    /** Returns a text with the same letter many times. */
    public static String letters(int length) {
        return String.join("", Collections.nCopies(length, "a"));
    }

    /** Returns a stream with the UTF-8 bytes of a text. */
    public static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Creates a filled object, down to a limit. */
    private Object bean(Class<?> type, int depth) {
        Object bean = construct(type, EMPTY, depth);
        int position = 0;
        for (Map.Entry<String, Method> setter : setters(type).entrySet()) {
            position++;
            Object value = typical(setter.getValue().getParameterTypes()[0], setter.getKey(), position, depth);
            if (value != null) {
                invoke(setter.getValue(), bean, value);
            }
        }
        return bean;
    }

    /** Returns a value for a type. The name and the position make it different from those of the other properties. */
    Object typical(Class<?> type, String name, int position, int depth) {
        if (type == String.class) {
            return name;
        } else if (type == boolean.class || type == Boolean.class) {
            return true;
        } else if (type == char.class || type == Character.class) {
            return 'a';
        } else if (type == BigDecimal.class) {
            return new BigDecimal(position + ".50");
        } else if (type == BigInteger.class) {
            return BigInteger.valueOf(position);
        } else if (type.isPrimitive() || Number.class.isAssignableFrom(type)) {
            // The same identifier everywhere, so that an object that is found is the one that was asked for.
            return number(type, "id".equals(name) ? 1 : position);
        } else if (type == Date.class) {
            return new Date(1726392600000L);
        } else if (type.isEnum()) {
            return type.getEnumConstants()[0];
        } else if (Collection.class.isAssignableFrom(type)) {
            return type.isAssignableFrom(ArrayList.class) ? new ArrayList<Object>() : null;
        }
        Method parse = parse(type);
        if (parse != null) {
            return invoke(parse, null, "2024-09-15");
        }
        boolean fillable = depth < MAX_DEPTH && isOwn(type) && !type.isInterface()
                && !Modifier.isAbstract(type.getModifiers()) && type.getConstructors().length > 0;
        return fillable ? bean(type, depth + 1) : null;
    }

    /** Turns a small number into the wanted type, or returns {@code null} for a type of numbers that it does not know. */
    static Object number(Class<?> type, long value) {
        if (type == int.class || type == Integer.class) {
            return (int) value;
        } else if (type == long.class || type == Long.class) {
            return value;
        } else if (type == double.class || type == Double.class) {
            return (double) value;
        } else if (type == float.class || type == Float.class) {
            return (float) value;
        } else if (type == short.class || type == Short.class) {
            return (short) value;
        } else if (type == byte.class || type == Byte.class) {
            return (byte) value;
        }
        return null;
    }

    /** Returns the zero of a primitive type. */
    private static Object zero(Class<?> type) {
        return Array.get(Array.newInstance(type, 1), 0);
    }

    /** Returns the method that reads a date type from a text, such as the one of the dates of Joda-Time and Java. */
    static Method parse(Class<?> type) {
        if (!type.getSimpleName().endsWith("LocalDate")) {
            return null;
        }
        for (Method method : type.getMethods()) {
            if ("parse".equals(method.getName()) && method.getParameterTypes().length == 1
                    && method.getParameterTypes()[0].isAssignableFrom(String.class)) {
                return method;
            }
        }
        return null;
    }

    /** Returns the setters of a class by the name of the property, in a fixed order. */
    static TreeMap<String, Method> setters(Class<?> type) {
        TreeMap<String, Method> setters = new TreeMap<String, Method>();
        for (Method method : type.getMethods()) {
            if (method.getName().matches("set[A-Z].*") && method.getParameterTypes().length == 1
                    && !Modifier.isStatic(method.getModifiers()) && !method.isBridge()) {
                setters.put(property(method.getName().substring(3)), method);
            }
        }
        return setters;
    }

    /** Returns a name that starts with a small letter. */
    private static String property(String name) {
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    // ---- stand-ins for interfaces

    /** Creates an object for an interface. Each method returns nothing, or a filled object of the type it promises. */
    private Object standIn(final Class<?> type, final boolean data) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new InvocationHandler() {
            /** Answers a call to any method of the interface. */
            @Override
            public Object invoke(Object proxy, Method method, Object[] arguments) {
                if (method.getDeclaringClass() == Object.class) {
                    return "equals".equals(method.getName()) ? (Object) (proxy == arguments[0])
                            : "hashCode".equals(method.getName()) ? (Object) 1 : type.getSimpleName();
                }
                calls.add(type.getSimpleName() + "." + method.getName()
                        + "(" + (arguments == null ? "" : describe(arguments)) + ")");
                Type promised = resolve(method.getGenericReturnType(), variables(type));
                return answer(method.getReturnType(), promised, data);
            }
        });
    }

    /** Returns what a stand-in gives back for a type. */
    private Object answer(Class<?> type, Type promised, boolean data) {
        if (type == void.class) {
            return null;
        }
        if (Collection.class.isAssignableFrom(type) && type.isAssignableFrom(ArrayList.class)) {
            Type element = promised instanceof ParameterizedType
                    ? ((ParameterizedType) promised).getActualTypeArguments()[0] : null;
            Object item = data && element instanceof Class ? typical((Class<?>) element, "found", 1, 1) : null;
            return item == null ? new ArrayList<Object>() : new ArrayList<Object>(Collections.singletonList(item));
        }
        if (type.isPrimitive()) {
            return data && type != boolean.class && type != char.class ? number(type, 1) : zero(type);
        }
        return data && promised instanceof Class ? typical((Class<?>) promised, "found", 1, 1) : null;
    }

    /** Returns the classes that an interface gives to the type variables of the interfaces it extends. */
    private static Map<TypeVariable<?>, Type> variables(Class<?> type) {
        Map<TypeVariable<?>, Type> variables = new HashMap<TypeVariable<?>, Type>();
        for (Type parent : type.getGenericInterfaces()) {
            if (parent instanceof ParameterizedType) {
                Class<?> raw = (Class<?>) ((ParameterizedType) parent).getRawType();
                Type[] arguments = ((ParameterizedType) parent).getActualTypeArguments();
                for (int i = 0; i < arguments.length; i++) {
                    variables.put(raw.getTypeParameters()[i], arguments[i]);
                }
                variables.putAll(variables(raw));
            }
        }
        return variables;
    }

    /** Replaces the type variables of a type, also the one inside a collection. */
    private static Type resolve(Type type, final Map<TypeVariable<?>, Type> variables) {
        if (type instanceof TypeVariable) {
            return variables.get(type);
        }
        if (type instanceof ParameterizedType) {
            final ParameterizedType generic = (ParameterizedType) type;
            final Type[] arguments = generic.getActualTypeArguments().clone();
            for (int i = 0; i < arguments.length; i++) {
                arguments[i] = resolve(arguments[i], variables);
            }
            return new ParameterizedType() {
                /** Returns the resolved arguments. */
                @Override
                public Type[] getActualTypeArguments() {
                    return arguments.clone();
                }

                /** Returns the class without its arguments. */
                @Override
                public Type getRawType() {
                    return generic.getRawType();
                }

                /** Returns the class around it. */
                @Override
                public Type getOwnerType() {
                    return generic.getOwnerType();
                }
            };
        }
        return type;
    }

    // ---- descriptions

    /** Describes some objects as one text. */
    String describe(Object... values) {
        StringBuilder text = new StringBuilder();
        for (Object value : values) {
            text.append(text.length() == 0 ? "" : ", ").append(text(value, 0));
        }
        return text.toString();
    }

    /** Describes an exception by its name without the package, its message and its cause. */
    String describeFailure(Throwable failure) {
        StringBuilder text = new StringBuilder("throws ");
        Throwable current = failure;
        for (int i = 0; current != null && i <= MAX_CAUSES; i++) {
            text.append(i == 0 ? "" : " caused by ").append(current.getClass().getSimpleName());
            // The messages of the JDK and of the libraries change between versions. The ones of the application do not.
            if (isOwn(current.getClass()) || createdByTheApplication(current)) {
                text.append(": ").append(current.getMessage());
            }
            current = current.getCause();
        }
        return text.toString();
    }

    /** Says whether code of the application created an exception. */
    private boolean createdByTheApplication(Throwable failure) {
        for (Class<?> type : FROM_THE_JVM) {
            if (type.isInstance(failure)) {
                return false;
            }
        }
        StackTraceElement[] trace = failure.getStackTrace();
        return trace.length > 0 && trace[0].getClassName().startsWith(packageName + ".");
    }

    /** Describes one value. Objects of the application show their properties, in the order of the names. */
    private String text(Object value, int depth) {
        if (value == null) {
            return "null";
        }
        if (value instanceof CharSequence || value instanceof Character) {
            return "'" + value + "'";
        }
        if (value instanceof Collection) {
            return texts((Collection<?>) value, depth);
        }
        if (value instanceof Map) {
            Map<String, String> sorted = new TreeMap<String, String>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                sorted.put(text(entry.getKey(), depth + 1), text(entry.getValue(), depth + 1));
            }
            return sorted.toString();
        }
        if (value instanceof byte[]) {
            return Arrays.toString((byte[]) value);
        }
        if (value instanceof Object[]) {
            return texts(Arrays.asList((Object[]) value), depth);
        }
        if (value instanceof Throwable) {
            return describeFailure((Throwable) value);
        }
        if (value instanceof Date) {
            return "Date(" + ((Date) value).getTime() + ")";
        }
        return isOwn(value.getClass()) && !(value instanceof Enum) ? properties(value, depth) : String.valueOf(value);
    }

    /** Describes the elements of a list in their order. */
    private String texts(Collection<?> values, int depth) {
        List<String> texts = new ArrayList<String>();
        for (Object value : values) {
            texts.add(text(value, depth + 1));
        }
        return texts.toString();
    }

    /** Says whether a method gives a property of an object. */
    static boolean isGetter(Method method) {
        return method.getName().matches("(get|is)[A-Z].*") && method.getParameterTypes().length == 0
                && method.getDeclaringClass() != Object.class && !Modifier.isStatic(method.getModifiers());
    }

    /** Describes an object of the application by its getters. */
    private String properties(Object value, int depth) {
        String name = value.getClass().getSimpleName();
        if (depth > MAX_DEPTH) {
            return name;
        }
        Map<String, String> properties = new TreeMap<String, String>();
        for (Method method : value.getClass().getMethods()) {
            if (isGetter(method)) {
                properties.put(property(method.getName().replaceFirst("^(get|is)", "")),
                        text(invoke(method, value), depth + 1));
            }
        }
        return name + properties;
    }

    // ---- reflection

    /** Calls a method or a constructor and throws what it throws. */
    static Object invoke(Executable member, Object target, Object... arguments) {
        try {
            member.setAccessible(true);
            return member instanceof Constructor ? ((Constructor<?>) member).newInstance(arguments)
                    : ((Method) member).invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw Observed.<RuntimeException>sneaky(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Lets a checked exception through as it is, because the exact one is part of the behavior. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E sneaky(Throwable failure) throws E {
        throw (E) failure;
    }
}
