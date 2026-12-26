package io.github.rnachoc.migra.rewrite.bytecode;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeModel;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.ConstantInstruction;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeDynamicInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.LineNumber;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDesc;
import java.lang.constant.DirectMethodHandleDesc;
import java.lang.constant.MethodTypeDesc;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads compiled classes. Bytecode gives exact types, which source text does not, and has the line numbers. Nothing of
 * the application is loaded or run.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class ClassFileReader {

    /** Class files of Java N have major version N + 44. */
    private static final int MAJOR_VERSION_OFFSET = 44;

    /**
     * Reads every class under a directory, ordered by name. A directory that does not exist has none. No compiler writes
     * symbolic links, and one could hide classes, so it is an error.
     */
    public List<ClassFacts> readDirectory(Path directory) {
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        try (Stream<Path> found = Files.walk(directory)) {
            List<Path> files = found.toList();
            files.stream().filter(Files::isSymbolicLink).findFirst().ifPresent(link -> {
                throw new AnalysisException("the build left a symbolic link among its classes: " + link.getFileName());
            });
            return files.stream().filter(file -> file.toString().endsWith(".class") && Files.isRegularFile(file))
                    .sorted().map(ClassFileReader::readFile).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Reads one file, or fails with its name. */
    private static ClassFacts readFile(Path file) {
        try {
            return read(Files.readAllBytes(file));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (IllegalArgumentException e) {
            throw new AnalysisException("not a readable class file: " + file.getFileName(), e);
        }
    }

    /** Reads one class. */
    static ClassFacts read(byte[] bytes) {
        ClassModel model = ClassFile.of().parse(bytes);
        List<CodeUse> uses = new ArrayList<>();
        addAnnotationTexts(model, uses);
        for (FieldModel field : model.fields()) {
            field.findAttribute(Attributes.constantValue()).ifPresent(constant ->
                    addConstant(constant.constant().constantValue(), "", 0, uses));
            addAnnotationTexts(field, uses);
        }
        for (MethodModel method : model.methods()) {
            addAnnotationTexts(method, uses);
            method.code().ifPresent(code -> addCode(signature(method), code, uses));
        }
        String source = model.findAttribute(Attributes.sourceFile())
                .map(attribute -> attribute.sourceFile().stringValue()).orElse(null);
        return new ClassFacts(model.thisClass().asInternalName().replace('/', '.'), source,
                model.majorVersion() - MAJOR_VERSION_OFFSET, ReferencedTypes.of(model), List.copyOf(uses));
    }

    /** Adds what the instructions of one method use. */
    private static void addCode(String method, CodeModel code, List<CodeUse> uses) {
        int line = 0;
        for (CodeElement element : code) {
            switch (element) {
                case LineNumber number -> line = number.line();
                case InvokeInstruction call when !call.owner().asInternalName().startsWith("[") ->
                        uses.add(new CodeUse.Member(method, line, call.owner().asInternalName().replace('/', '.'),
                                signature(call.name().stringValue(), call.typeSymbol())));
                case FieldInstruction field ->
                        uses.add(new CodeUse.Member(method, line, field.owner().asInternalName().replace('/', '.'),
                                field.name().stringValue()));
                case ConstantInstruction constant -> addConstant(constant.constantValue(), method, line, uses);
                case InvokeDynamicInstruction dynamic -> {
                    for (ConstantDesc argument : dynamic.bootstrapArgs()) {
                        addConstant(argument, method, line, uses);
                    }
                }
                default -> { }
            }
        }
    }

    /** Adds a constant if it is a string, a class or a method reference. */
    private static void addConstant(ConstantDesc constant, String method, int line, List<CodeUse> uses) {
        switch (constant) {
            case String text -> uses.add(new CodeUse.Text(method, line, text));
            case ClassDesc type when type.isClassOrInterface() ->
                    uses.add(new CodeUse.ClassLiteral(method, line, binaryName(type)));
            case DirectMethodHandleDesc handle when handle.owner().isClassOrInterface() && isMethod(handle) ->
                    uses.add(new CodeUse.Member(method, line, binaryName(handle.owner()), signature(handle.methodName(),
                            MethodTypeDesc.ofDescriptor(handle.lookupDescriptor()))));
            case null, default -> { }
        }
    }

    /** Says whether a method handle is a method or a constructor, and not a field access. */
    private static boolean isMethod(DirectMethodHandleDesc handle) {
        return handle.lookupDescriptor().startsWith("(");
    }

    /** Adds the strings in the annotations of a class, a field or a method. */
    private static void addAnnotationTexts(AttributedElement element, List<CodeUse> uses) {
        element.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(attribute ->
                attribute.annotations().forEach(annotation -> addAnnotationTexts(annotation, uses)));
        element.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(attribute ->
                attribute.annotations().forEach(annotation -> addAnnotationTexts(annotation, uses)));
    }

    /** Adds the strings of one annotation. */
    private static void addAnnotationTexts(Annotation annotation, List<CodeUse> uses) {
        for (AnnotationElement element : annotation.elements()) {
            addAnnotationTexts(element.value(), uses);
        }
    }

    /** Adds the strings of one annotation value, which may be a list or another annotation. */
    private static void addAnnotationTexts(AnnotationValue value, List<CodeUse> uses) {
        switch (value) {
            case AnnotationValue.OfString text -> uses.add(new CodeUse.Text("", 0, text.stringValue()));
            case AnnotationValue.OfArray array -> array.values().forEach(item -> addAnnotationTexts(item, uses));
            case AnnotationValue.OfAnnotation nested -> addAnnotationTexts(nested.annotation(), uses);
            default -> { }
        }
    }

    /** Returns {@code name(parameters)} of a method of the application. */
    private static String signature(MethodModel method) {
        return signature(method.methodName().stringValue(), method.methodTypeSymbol());
    }

    /** Returns {@code name(parameters)}, with types as in Java source. */
    private static String signature(String name, MethodTypeDesc type) {
        return type.parameterList().stream().map(ClassFileReader::sourceName)
                .collect(Collectors.joining(",", name + "(", ")"));
    }

    /** Returns a type as in Java source: {@code int}, {@code byte[]} or {@code java.util.Map.Entry}. */
    private static String sourceName(ClassDesc type) {
        if (type.isArray()) {
            return sourceName(type.componentType()) + "[]";
        }
        return type.isPrimitive() ? type.displayName() : binaryName(type).replace('$', '.');
    }

    /** Returns the binary name of a class. */
    private static String binaryName(ClassDesc type) {
        String descriptor = type.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }
}
