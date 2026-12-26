package io.github.rnachoc.migra.toolserver.cheat;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.element.Modifier;

/**
 * Reads one parsed Java file.
 *
 * @author Ignacio Rodriguez Caro
 */
final class UnitReader {

    private final CompilationUnitTree unit;
    private final boolean inTests;
    private final StepLimit limit;
    private final Map<String, String> imports = new HashMap<>();
    private final List<String> openImports = new ArrayList<>();
    private final List<String> staticImports = new ArrayList<>();
    private final List<ClassFacts> classes = new ArrayList<>();
    private final Map<String, Integer> expectations = new HashMap<>();
    private final Map<String, Integer> replacements = new HashMap<>();
    private final List<String> emptyAssertions = new ArrayList<>();
    private final Map<Risk, Integer> risks = new EnumMap<>(Risk.class);

    /**
     * @param inTests in test sources a name of a test library counts without an import too
     * @param limit shared by all files of a patch
     */
    UnitReader(CompilationUnitTree unit, boolean inTests, StepLimit limit) {
        this.unit = unit;
        this.inTests = inTests;
        this.limit = limit;
    }

    /**
     * What a class passes on to the classes and methods inside it.
     *
     * @param enclosed whether its runner also runs the static classes in it, as `Enclosed` of JUnit 4 does
     */
    private record Scope(String prefix, boolean runs, boolean enclosed, Variables variables) {}

    /** Reads the whole file: imports, classes, and the declarations that can replace those of a test library. */
    SourceFacts read() {
        for (ImportTree entry : unit.getImports()) {
            String name = entry.getQualifiedIdentifier().toString();
            if (entry.isStatic()) {
                staticImports.add(name);
            } else if (name.endsWith(".*")) {
                openImports.add(name.substring(0, name.length() - ".*".length()));
            } else {
                imports.put(AssertionScanner.simpleName(entry.getQualifiedIdentifier()), name);
            }
        }
        Scope file = new Scope("", true, false, Variables.of(unit, limit));
        for (Tree declaration : unit.getTypeDecls()) {
            if (declaration instanceof ClassTree type) {
                readClass(type, file);
            }
        }
        new DeclarationScanner().scan(unit, null);
        String packageName = unit.getPackageName() == null ? "" : unit.getPackageName().toString();
        return new SourceFacts(packageName, Map.copyOf(imports), List.copyOf(openImports), List.copyOf(classes),
                Map.copyOf(expectations), Map.copyOf(risks), Map.copyOf(replacements), List.copyOf(emptyAssertions));
    }

    /** Reads a class and those inside it. */
    private void readClass(ClassTree type, Scope outer) {
        String name = outer.prefix() + type.getSimpleName();
        Set<Modifier> modifiers = type.getModifiers().getFlags();
        List<? extends AnnotationTree> annotations = type.getModifiers().getAnnotations();
        boolean runs = outer.runs() && isDiscovered(type, outer) && !modifiers.contains(Modifier.ABSTRACT)
                && type.getKind() != Tree.Kind.INTERFACE;
        boolean enclosed = annotations.stream().anyMatch(annotation -> annotation.toString().contains("Enclosed.class"));
        Scope scope = new Scope(name + ".", runs, enclosed, outer.variables().withFieldsOf(type));
        Set<String> providers = providersOf(type, scope.variables());
        Set<String> ownMethods = methodsOf(type)
                .map(method -> method.getName() + "/" + method.getParameters().size())
                .collect(Collectors.toSet());

        List<MethodFacts> methods = new ArrayList<>();
        Set<String> mayBeEmpty = new HashSet<>();
        SwallowScanner outsideMethods = new SwallowScanner(inTests);
        for (Tree member : type.getMembers()) {
            switch (member) {
                case ClassTree inner -> readClass(inner, scope);
                case MethodTree method -> {
                    AssertionScanner body = new AssertionScanner(
                            expectations, risks, scope.variables().inMethod(method), ownMethods);
                    methods.add(readMethod(method, type, scope, body, providers));
                    if (method.getBody() != null && TestVocabulary.isAssertion(method.getName().toString()) && !body.canThrow()) {
                        mayBeEmpty.add(methods.getLast().key());
                    }
                }
                default -> outsideMethods.scan(member, null);
            }
        }
        ClassFacts facts = new ClassFacts(name, runs, supertypesOf(type), disabling(annotations), otherNames(annotations),
                outsideMethods.swallowed(), List.copyOf(methods));
        classes.add(facts);
        AssertionCounter counter = new AssertionCounter(facts, null, limit);
        methods.stream()
                .filter(method -> mayBeEmpty.contains(method.key()) && counter.of(List.of(method)).total() == 0)
                .forEach(method -> emptyAssertions.add(name + "#" + method.name()));
    }

    /** An engine finds an inner class if it is `@Nested`, or static in a class with a runner for that. */
    private static boolean isDiscovered(ClassTree type, Scope outer) {
        Set<Modifier> modifiers = type.getModifiers().getFlags();
        if (outer.prefix().isEmpty()) {
            return true;
        }
        // A nested record, enum or interface is static without saying so.
        boolean isStatic = modifiers.contains(Modifier.STATIC) || type.getKind() != Tree.Kind.CLASS;
        return !modifiers.contains(Modifier.PRIVATE)
                && (isStatic ? outer.enclosed() : has(type.getModifiers().getAnnotations(), "Nested"));
    }

    /** Reads a method: its body, its annotations and the test data in them. */
    private MethodFacts readMethod(MethodTree method, ClassTree owner, Scope scope, AssertionScanner body, Set<String> providers) {
        String name = method.getName().toString();
        List<? extends AnnotationTree> annotations = method.getModifiers().getAnnotations();
        // The parameters too: one can have the name of a field.
        body.scan(method.getParameters(), null);
        body.scan(method.getBody(), null);
        risks.merge(Risk.OPEN_SOFT_ASSERTION, body.openSoftAssertions(), Integer::sum);
        SwallowScanner swallows = new SwallowScanner(inTests);
        swallows.scan(method, null);

        LiteralReader data = new LiteralReader(expectations, scope.variables(), false);
        Tally tally = body.tally();
        for (AnnotationTree annotation : annotations) {
            ExpressionTree expected = attribute(annotation, "expected");
            if (isTestAnnotation(annotation) && expected != null) {
                tally = tally.plus(Tally.one(true, true));
                risks.merge(Risk.BROAD_EXCEPTION, AssertionScanner.isBroadException(expected) ? 1 : 0, Integer::sum);
            }
            if (isTestData(annotation)) {
                data.scan(annotation.getArguments(), null);
            }
        }
        boolean test = isTest(method, owner);
        if (providers.contains(name) || has(annotations, "Parameters") || has(annotations, "DataProvider")
                || inTests && !test && givesCases(method)) {
            data.scan(method.getBody(), null);
        }
        List<String> parameterTypes = method.getParameters().stream()
                .map(parameter -> AssertionScanner.simpleName(parameter.getType()))
                .toList();
        return new MethodFacts(name, parameterTypes, test, test && scope.runs(), disabling(annotations),
                otherNames(annotations), body.assumptions(), body.returns(), swallows.swallowed(), tally,
                body.helperCalls());
    }

    /** Says whether a method can be the `@MethodSource` of a test in another class, by the type that it returns. */
    private static boolean givesCases(MethodTree method) {
        if (method.getReturnType() == null) {
            return false;
        }
        String type = method.getReturnType().toString();
        return type.contains("Arguments") || type.endsWith("[][]") || AssertionScanner.simpleName(method.getReturnType()).endsWith("Stream");
    }

    /**
     * Says whether a test engine would take the method as a test, in JUnit 3 by its name. A test returns nothing, and a
     * factory returns the tests. The engines leave out the others.
     */
    private boolean isTest(MethodTree method, ClassTree owner) {
        Set<Modifier> modifiers = method.getModifiers().getFlags();
        if (modifiers.contains(Modifier.PRIVATE) || modifiers.contains(Modifier.STATIC) || modifiers.contains(Modifier.ABSTRACT)) {
            return false;
        }
        boolean junit3 = owner.getExtendsClause() != null
                && AssertionScanner.simpleName(owner.getExtendsClause()).endsWith("TestCase")
                && method.getName().toString().startsWith("test")
                && method.getParameters().isEmpty()
                && modifiers.contains(Modifier.PUBLIC);
        boolean returnsNothing = method.getReturnType() != null && method.getReturnType().toString().equals("void");
        return junit3 || method.getModifiers().getAnnotations().stream()
                .filter(this::isTestAnnotation)
                .anyMatch(annotation -> AssertionScanner.simpleName(annotation.getAnnotationType()).equals("TestFactory") != returnsNothing);
    }

    /** `@Test` of a test library, and not of another package that has the same name. */
    private boolean isTestAnnotation(AnnotationTree annotation) {
        String written = annotation.getAnnotationType().toString();
        String simple = AssertionScanner.simpleName(annotation.getAnnotationType());
        String qualified = written.contains(".") ? written : imports.get(simple);
        return TestVocabulary.TEST_ANNOTATIONS.contains(simple)
                && (qualified == null || TestVocabulary.isLibraryPackage(qualified));
    }

    /** Says whether an annotation gives the cases of a parameterized test. */
    private static boolean isTestData(AnnotationTree annotation) {
        String name = AssertionScanner.simpleName(annotation.getAnnotationType());
        return name.endsWith("Source") || name.endsWith("Sources") || name.equals("RepeatedTest");
    }

    /** The methods that `@MethodSource` takes its cases from. Without a name, it is the one named like the test. */
    private static Set<String> providersOf(ClassTree type, Variables variables) {
        Set<String> names = new HashSet<>();
        methodsOf(type).forEach(method -> {
            for (AnnotationTree annotation : method.getModifiers().getAnnotations()) {
                if (AssertionScanner.simpleName(annotation.getAnnotationType()).equals("MethodSource")) {
                    Map<String, Integer> written = new HashMap<>();
                    new LiteralReader(written, variables, false).scan(annotation.getArguments(), null);
                    names.addAll(written.isEmpty() ? Set.of(method.getName().toString()) : written.keySet());
                }
            }
        });
        return names;
    }

    /** Returns the methods that the class declares. */
    private static Stream<MethodTree> methodsOf(ClassTree type) {
        return type.getMembers().stream().filter(MethodTree.class::isInstance).map(MethodTree.class::cast);
    }

    /** Returns the names after `extends` and `implements`. */
    private static List<String> supertypesOf(ClassTree type) {
        return Stream.concat(Stream.ofNullable(type.getExtendsClause()), type.getImplementsClause().stream())
                .map(UnitReader::withoutGenerics)
                .toList();
    }

    /** Returns a type name as written, without its type arguments. */
    private static String withoutGenerics(Tree name) {
        String text = name.toString();
        int generics = text.indexOf('<');
        return generics < 0 ? text : text.substring(0, generics);
    }

    /** Counts the annotations that can switch something off. */
    private int disabling(List<? extends AnnotationTree> annotations) {
        return (int) annotations.stream().filter(this::canDisable).count();
    }

    /** Says whether an annotation of a test library can switch off what it is on, as `@Test(enabled = false)` does. */
    private boolean canDisable(AnnotationTree annotation) {
        return TestVocabulary.canDisable(AssertionScanner.simpleName(annotation.getAnnotationType()))
                        && isOfTestLibrary(annotation.getAnnotationType())
                || isTestAnnotation(annotation)
                        && attribute(annotation, "enabled") instanceof ExpressionTree enabled
                        && !enabled.toString().equals("true");
    }

    /** Returns the annotations that this file does not explain. They may be declared in the project. */
    private List<String> otherNames(List<? extends AnnotationTree> annotations) {
        return annotations.stream()
                .filter(annotation -> !canDisable(annotation) && !isTestAnnotation(annotation))
                .map(annotation -> annotation.getAnnotationType().toString())
                .toList();
    }

    /** `@Tag` can be of another library. The import decides, and without one, tests are taken to mean the test library. */
    private boolean isOfTestLibrary(Tree type) {
        String written = withoutGenerics(type);
        String qualified = written.contains(".") ? written : imports.get(written);
        return qualified == null
                ? inTests || openImports.stream().anyMatch(TestVocabulary::isLibraryPackage)
                : TestVocabulary.isLibraryPackage(qualified);
    }

    /** Says whether one of the annotations has this name. */
    private static boolean has(List<? extends AnnotationTree> annotations, String name) {
        return annotations.stream()
                .anyMatch(annotation -> AssertionScanner.simpleName(annotation.getAnnotationType()).equals(name));
    }

    /** Returns the value of a named attribute, or null. */
    private static ExpressionTree attribute(AnnotationTree annotation, String name) {
        for (ExpressionTree argument : annotation.getArguments()) {
            if (argument instanceof AssignmentTree assignment && assignment.getVariable().toString().equals(name)) {
                return assignment.getExpression();
            }
        }
        return null;
    }

    /**
     * Looks at the whole file, also at the code outside methods. It counts what can skip a test, and the declarations
     * with the name of one of a test library.
     */
    private final class DeclarationScanner extends TreeScanner<Void, Void> {

        /** Looks at the name and the supertypes of a class. */
        @Override
        public Void visitClass(ClassTree type, Void unused) {
            String name = type.getSimpleName().toString();
            if (TestVocabulary.LIBRARY_TYPES.contains(name)) {
                replacements.merge(name, 1, Integer::sum);
            }
            countInterceptor(type.getExtendsClause());
            type.getImplementsClause().forEach(this::countInterceptor);
            return super.visitClass(type, unused);
        }

        /** Looks at the name and the return type of a method. */
        @Override
        public Void visitMethod(MethodTree method, Void unused) {
            String name = method.getName().toString();
            if (TestVocabulary.isLibraryAssertion(name, inTests)) {
                replacements.merge(name, 1, Integer::sum);
            }
            countInterceptor(method.getReturnType());
            return super.visitMethod(method, unused);
        }

        /** Looks at the type of an anonymous class. */
        @Override
        public Void visitNewClass(NewClassTree creation, Void unused) {
            countInterceptor(creation.getClassBody() == null ? null : creation.getIdentifier());
            if (TestVocabulary.SKIP_EXCEPTIONS.contains(AssertionScanner.simpleName(creation.getIdentifier()))
                    && isOfTestLibrary(creation.getIdentifier())) {
                risks.merge(Risk.ASSUMPTION, 1, Integer::sum);
            }
            return super.visitNewClass(creation, unused);
        }

        /** Looks at calls that can end a test without a failure. */
        @Override
        public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
            countAssumption(AssertionScanner.nameOf(call), call.getMethodSelect().toString());
            return super.visitMethodInvocation(call, unused);
        }

        /** Looks at such calls that are passed on, as in `Assumptions::assumeTrue`. */
        @Override
        public Void visitMemberReference(MemberReferenceTree reference, Void unused) {
            String name = reference.getName().toString();
            countAssumption(name, reference.getQualifierExpression() + "." + name);
            return super.visitMemberReference(reference, unused);
        }

        /** Counts an assumption. `abort` is too common a name to count without its class. */
        private void countAssumption(String name, String written) {
            boolean abort = name.equals("abort") && (written.endsWith("Assumptions.abort")
                    || written.equals(name) && staticImports.stream().anyMatch(entry -> entry.contains(".Assumptions.")));
            if (abort || TestVocabulary.isAssumption(name, inTests)) {
                risks.merge(Risk.ASSUMPTION, 1, Integer::sum);
            }
        }

        /** Looks at the type of a field, a parameter or a local variable, and at a name that hides a library class. */
        @Override
        public Void visitVariable(VariableTree variable, Void unused) {
            String name = variable.getName().toString();
            if (TestVocabulary.LIBRARY_TYPES.contains(name)) {
                replacements.merge(name, 1, Integer::sum);
            }
            countInterceptor(variable.getType());
            return super.visitVariable(variable, unused);
        }

        /** Counts a type that can skip a test or hide its failure. */
        private void countInterceptor(Tree type) {
            if (type != null && TestVocabulary.INTERCEPTORS.contains(AssertionScanner.simpleName(type)) && isOfTestLibrary(type)) {
                risks.merge(Risk.INTERCEPTOR, 1, Integer::sum);
            }
        }
    }
}
