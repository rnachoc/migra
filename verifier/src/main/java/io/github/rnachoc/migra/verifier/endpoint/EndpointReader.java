package io.github.rnachoc.migra.verifier.endpoint;

import io.github.rnachoc.migra.verifier.VerifierException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.attribute.MethodParametersAttribute;
import java.lang.classfile.constantpool.Utf8Entry;
import java.lang.constant.ClassDesc;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Finds the operations of an application in the Spring MVC annotations of its compiled controllers. It reads the class
 * files and runs nothing. Mappings in a parent class, in an interface or in XML are not found.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class EndpointReader {

    private static final String WEB_ANNOTATIONS = "Lorg/springframework/web/bind/annotation/";
    /** The HTTP method of each annotation. The one without a method names it in an element. */
    private static final Map<String, String> MAPPINGS = Map.of("RequestMapping;", "", "GetMapping;", "GET",
            "PostMapping;", "POST", "PutMapping;", "PUT", "PatchMapping;", "PATCH", "DeleteMapping;", "DELETE");

    /** Returns the operations in some directories with class files, ordered by path and method. */
    public List<Endpoint> read(List<Path> directories) {
        List<Endpoint> endpoints = new ArrayList<>();
        for (Path directory : directories) {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.filter(path -> path.toString().endsWith(".class")).sorted().toList()) {
                    readClass(ClassFile.of().parse(file), endpoints);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (IllegalArgumentException e) {
                throw new VerifierException("a class file of " + directory.getFileName() + " is not readable", e);
            }
        }
        return endpoints.stream().distinct().sorted(Comparator.comparing(Endpoint::path)
                .thenComparing(Endpoint::method)).toList();
    }

    /** Adds the operations of one class. Its own mapping is the start of every path. */
    private static void readClass(ClassModel model, List<Endpoint> endpoints) {
        List<String> prefixes = find(annotations(model), "RequestMapping;")
                .map(EndpointReader::paths).orElse(List.of(""));
        for (MethodModel method : model.methods()) {
            for (Annotation annotation : annotations(method)) {
                String name = webName(annotation);
                if (!MAPPINGS.containsKey(name)) {
                    continue;
                }
                List<Endpoint.Parameter> parameters = new ArrayList<>();
                boolean readsBody = readParameters(method, parameters);
                String consumes = texts(annotation, "consumes").stream().findFirst().orElse("");
                for (String httpMethod : httpMethods(annotation, MAPPINGS.get(name))) {
                    for (String prefix : prefixes) {
                        for (String path : paths(annotation)) {
                            endpoints.add(new Endpoint(httpMethod, join(prefix, path), List.copyOf(parameters), consumes,
                                    readsBody));
                        }
                    }
                }
            }
        }
    }

    /** Adds the parameters that come from the path or the query, and says whether one is the body. */
    private static boolean readParameters(MethodModel method, List<Endpoint.Parameter> parameters) {
        List<List<Annotation>> all = method.findAttribute(Attributes.runtimeVisibleParameterAnnotations())
                .map(attribute -> attribute.parameterAnnotations()).orElse(List.of());
        List<ClassDesc> types = method.methodTypeSymbol().parameterList();
        boolean readsBody = false;
        for (int i = 0; i < all.size(); i++) {
            for (Annotation annotation : all.get(i)) {
                String name = webName(annotation);
                readsBody |= "RequestBody;".equals(name);
                if ("PathVariable;".equals(name) || "RequestParam;".equals(name)) {
                    parameters.add(parameter(annotation, method, types, i + types.size() - all.size()));
                }
            }
        }
        return readsBody;
    }

    /** Describes one parameter by its annotation. Without a name there, Spring takes the one in the code. */
    private static Endpoint.Parameter parameter(Annotation annotation, MethodModel method, List<ClassDesc> types,
                                                int index) {
        String name = Stream.of("value", "name").flatMap(key -> texts(annotation, key).stream()).findFirst()
                .or(() -> parameterName(method, types, index)).orElse("arg" + index);
        boolean optional = element(annotation, "required").stream()
                .anyMatch(value -> value instanceof AnnotationValue.OfBoolean flag && !flag.booleanValue());
        boolean required = !optional && element(annotation, "defaultValue").isEmpty();
        return new Endpoint.Parameter(name, "PathVariable;".equals(webName(annotation)), sourceName(types.get(index)),
                required);
    }

    /** Returns the name of a parameter, from the option {@code -parameters} or from the debug information. */
    private static Optional<String> parameterName(MethodModel method, List<ClassDesc> types, int index) {
        Optional<String> declared = method.findAttribute(Attributes.methodParameters())
                .map(MethodParametersAttribute::parameters).filter(parameters -> index < parameters.size())
                .flatMap(parameters -> parameters.get(index).name()).map(Utf8Entry::stringValue);
        if (declared.isPresent()) {
            return declared;
        }
        int slot = 1;
        for (int i = 0; i < index; i++) {
            String type = types.get(i).descriptorString();
            slot += "J".equals(type) || "D".equals(type) ? 2 : 1;
        }
        int wanted = slot;
        return method.code().flatMap(code -> code.findAttribute(Attributes.localVariableTable()))
                .flatMap(table -> table.localVariables().stream()
                        .filter(variable -> variable.slot() == wanted && variable.startPc() == 0)
                        .map(variable -> variable.name().stringValue()).findFirst());
    }

    /** Returns the annotations of a class or a method. */
    private static List<Annotation> annotations(AttributedElement element) {
        return element.findAttribute(Attributes.runtimeVisibleAnnotations())
                .map(attribute -> attribute.annotations()).orElse(List.of());
    }

    /** Returns the annotation of Spring MVC with a name, if it is there. */
    private static Optional<Annotation> find(List<Annotation> annotations, String name) {
        return annotations.stream().filter(annotation -> name.equals(webName(annotation))).findFirst();
    }

    /** Returns the simple name of an annotation of Spring MVC with a semicolon, or an empty text. */
    private static String webName(Annotation annotation) {
        String descriptor = annotation.className().stringValue();
        return descriptor.startsWith(WEB_ANNOTATIONS) ? descriptor.substring(WEB_ANNOTATIONS.length()) : "";
    }

    /** Returns the paths of a mapping, or an empty one. */
    private static List<String> paths(Annotation mapping) {
        List<String> paths = Stream.of("value", "path").flatMap(name -> texts(mapping, name).stream()).toList();
        return paths.isEmpty() ? List.of("") : paths;
    }

    /** Returns the HTTP methods of a mapping. One that takes any method counts as GET. */
    private static List<String> httpMethods(Annotation mapping, String fixed) {
        if (!fixed.isEmpty()) {
            return List.of(fixed);
        }
        List<String> methods = texts(mapping, "method");
        return methods.isEmpty() ? List.of("GET") : methods;
    }

    /** Returns the texts or the names of constants in one element of an annotation. */
    private static List<String> texts(Annotation annotation, String name) {
        return element(annotation, name).stream()
                .flatMap(value -> value instanceof AnnotationValue.OfArray array ? array.values().stream()
                        : Stream.of(value))
                .map(value -> switch (value) {
                    case AnnotationValue.OfString text -> text.stringValue();
                    case AnnotationValue.OfEnum constant -> constant.constantName().stringValue();
                    default -> "";
                })
                .filter(text -> !text.isEmpty()).toList();
    }

    /** Returns one element of an annotation. It is only there when the code writes it. */
    private static Optional<AnnotationValue> element(Annotation annotation, String name) {
        return annotation.elements().stream().filter(element -> name.equals(element.name().stringValue()))
                .map(AnnotationElement::value).findFirst();
    }

    /** Joins the path of a class and the one of a method with one slash. */
    private static String join(String prefix, String path) {
        String trimmed = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
        String start = trimmed.isEmpty() || trimmed.startsWith("/") ? trimmed : "/" + trimmed;
        String joined = path.isEmpty() || path.startsWith("/") ? start + path : start + "/" + path;
        return joined.isEmpty() ? "/" : joined;
    }

    /** Returns the name of a type as in Java source. */
    private static String sourceName(ClassDesc type) {
        return type.packageName().isEmpty() ? type.displayName() : type.packageName() + "." + type.displayName();
    }
}
