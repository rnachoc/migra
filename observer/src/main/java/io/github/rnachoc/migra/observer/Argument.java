package io.github.rnachoc.migra.observer;

import java.io.InputStream;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * An argument of a call, as a value and as the Java code that makes the same value. It never changes: a change gives a new
 * argument.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Argument {

    /** The name of the only slot of an argument that is not an object with properties. */
    static final String SELF = "";

    /** How an argument is made. */
    enum Kind {
        /** A text, a number or another value with a literal. */
        LITERAL,
        /** An object of the application with a value in each property. */
        BEAN,
        /** A list with one of those objects. */
        LIST,
        /** A stream with a text. */
        STREAM,
        /** A typical value of another type, such as a date. */
        OTHER
    }

    private final Kind kind;
    private final Class<?> type;
    /** The value of a literal or the text of a stream, with the name {@link #SELF}, or the changed properties. */
    private final Map<String, Object> values;

    /** Creates an argument. */
    private Argument(Kind kind, Class<?> type, Map<String, Object> values) {
        this.kind = kind;
        this.type = type;
        this.values = Collections.unmodifiableMap(values);
    }

    /** Returns the typical argument for a parameter, or {@code null} if there is no way to make one. */
    static Argument of(Class<?> type, Type generic, int position, Observed observed) {
        if (isLiteral(type)) {
            return new Argument(Kind.LITERAL, type,
                    Collections.singletonMap(SELF, observed.typical(type, "value", position, 0)));
        }
        if (type == InputStream.class) {
            return new Argument(Kind.STREAM, type, Collections.<String, Object>singletonMap(SELF, "a;b;c\n"));
        }
        if (isBean(type, observed)) {
            return new Argument(Kind.BEAN, type, Collections.<String, Object>emptyMap());
        }
        if (type.isAssignableFrom(List.class) && generic instanceof ParameterizedType) {
            Type element = ((ParameterizedType) generic).getActualTypeArguments()[0];
            return element instanceof Class && isBean((Class<?>) element, observed)
                    ? new Argument(Kind.LIST, (Class<?>) element, Collections.<String, Object>emptyMap()) : null;
        }
        return type != Object.class && observed.typical(type, "value", 1, 1) != null
                ? new Argument(Kind.OTHER, type, Collections.<String, Object>emptyMap()) : null;
    }

    /** Says whether a type has literals in Java, or almost. */
    static boolean isLiteral(Class<?> type) {
        return type == String.class || type == Boolean.class || type == Character.class || type.isPrimitive()
                || isNumber(type);
    }

    /** Says whether a type is a number that this class can write. */
    static boolean isNumber(Class<?> type) {
        return type == BigDecimal.class || type == BigInteger.class || Observed.number(type, 1) != null;
    }

    /** Says whether a class of the application can be created and filled. */
    static boolean isBean(Class<?> type, Observed observed) {
        return observed.isOwn(type) && !Throwable.class.isAssignableFrom(type) && Modifier.isPublic(type.getModifiers()) && !Modifier.isAbstract(type.getModifiers())
                && !type.isEnum() && type.getConstructors().length > 0 && !Observed.setters(type).isEmpty();
    }

    /** Returns the places where another value can go: the properties of an object, or the argument itself. */
    Map<String, Class<?>> slots() {
        Map<String, Class<?>> slots = new TreeMap<String, Class<?>>();
        if (kind == Kind.LITERAL) {
            slots.put(SELF, type);
        } else if (kind == Kind.STREAM) {
            slots.put(SELF, String.class);
        } else if (kind != Kind.OTHER) {
            for (String name : Observed.setters(type).keySet()) {
                Class<?> property = Observed.setters(type).get(name).getParameterTypes()[0];
                if (isLiteral(property)) {
                    slots.put(name, property);
                }
            }
        }
        return slots;
    }

    /** Returns the same argument with another value in one place. */
    Argument with(String slot, Object value) {
        Map<String, Object> changed = new TreeMap<String, Object>(values);
        changed.put(slot, value);
        return new Argument(kind, type, changed);
    }

    /** Makes the value. */
    Object make(Observed observed) {
        switch (kind) {
            case LITERAL:
                return values.get(SELF);
            case STREAM:
                return values.get(SELF) == null ? null : Observed.stream((String) values.get(SELF));
            case OTHER:
                return observed.value(type);
            default:
                List<Object> changes = new ArrayList<Object>();
                for (Map.Entry<String, Object> change : values.entrySet()) {
                    changes.add(change.getKey());
                    changes.add(change.getValue());
                }
                Object bean = observed.bean(type, changes.toArray());
                return kind == Kind.LIST ? Collections.singletonList(bean) : bean;
        }
    }

    /** Writes the Java code that makes the value. */
    String code(Imports imports) {
        switch (kind) {
            case LITERAL:
                return values.get(SELF) == null ? "(" + imports.name(type) + ") null" : literal(values.get(SELF), imports);
            case STREAM:
                return values.get(SELF) == null ? "(" + imports.name(type) + ") null"
                        : "Observed.stream(" + literal(values.get(SELF), imports) + ")";
            case OTHER:
                return "observed.value(" + imports.name(type) + ".class)";
            default:
                StringBuilder code = new StringBuilder("observed.bean(").append(imports.name(type)).append(".class");
                for (Map.Entry<String, Object> change : values.entrySet()) {
                    code.append(", ").append(quote(change.getKey())).append(", ").append(literal(change.getValue(), imports));
                }
                code.append(")");
                return kind == Kind.LIST ? imports.name(Collections.class) + ".singletonList(" + code + ")" : code.toString();
        }
    }

    /** Writes a value as Java code. */
    static String literal(Object value, Imports imports) {
        if (value instanceof String) {
            String text = (String) value;
            return text.length() > 10 && text.equals(Observed.letters(text.length()))
                    ? "Observed.letters(" + text.length() + ")" : quote(text);
        } else if (value instanceof Character) {
            return "'" + value + "'";
        } else if (value instanceof BigDecimal || value instanceof BigInteger) {
            return "new " + imports.name(value.getClass()) + "(\"" + value + "\")";
        } else if (value instanceof Long) {
            return value + "L";
        } else if (value instanceof Float) {
            return value + "f";
        } else if (value instanceof Short || value instanceof Byte) {
            return "(" + (value instanceof Short ? "short" : "byte") + ") " + value;
        }
        return String.valueOf(value);
    }

    /** Writes a text as a Java literal with only ASCII characters. */
    static String quote(String text) {
        StringBuilder code = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '\n':
                    code.append("\\n");
                    break;
                case '\r':
                    code.append("\\r");
                    break;
                case '\t':
                    code.append("\\t");
                    break;
                case '"':
                case '\\':
                    code.append('\\').append(c);
                    break;
                default:
                    code.append(c >= ' ' && c < 127 ? String.valueOf(c) : String.format("\\u%04x", (int) c));
            }
        }
        return code.append('"').toString();
    }
}
