package io.github.rnachoc.migra.rewrite.bytecode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.rewrite.AnalysisException;
import io.github.rnachoc.migra.rewrite.Sources;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Checks what the reader takes out of a class file.
 *
 * @author Ignacio Rodriguez Caro
 */
class ClassFileReaderTest {

    @TempDir
    private Path directory;

    /** Compiles one class called {@code a.A} and reads it. */
    private ClassFacts read(String body) throws IOException {
        Path classes = Sources.compileOne(directory, "a/A.java", "package a;\n" + body);
        return new ClassFileReader().readDirectory(classes).stream()
                .filter(facts -> facts.name().equals("a.A")).findFirst().orElseThrow();
    }

    /** The name, the source file and the Java version come from the class file. */
    @Test
    void readsWhatTheClassSaysAboutItself() throws IOException {
        ClassFacts facts = read("class A { }");

        assertEquals("a.A", facts.name());
        assertEquals("a", facts.packageName());
        assertEquals("A.java", facts.sourceFile());
        assertEquals(8, facts.javaVersion());
    }

    /** A symbolic link could hide classes from the report, so it is an error at any depth. */
    @Test
    void refusesSymbolicLinks() throws IOException {
        Path classes = Sources.compileOne(directory, "a/A.java", "package a; class A { }");
        Path root = Files.createDirectories(directory.resolve("root"));
        Files.createSymbolicLink(root.resolve("a"), classes.resolve("a"));
        Path link = Files.createSymbolicLink(directory.resolve("link"), classes);
        Path broken = Files.createSymbolicLink(directory.resolve("broken"), directory.resolve("missing"));

        for (Path bad : List.of(root, link, broken)) {
            assertThrows(AnalysisException.class, () -> new ClassFileReader().readDirectory(bad));
        }
        assertTrue(new ClassFileReader().readDirectory(directory.resolve("missing")).isEmpty());
    }

    /** Calls, constructors and field accesses keep their owner, their signature, their method and their line. */
    @Test
    void readsMembersWithTheirLine() throws IOException {
        ClassFacts facts = read("""
                class A {
                    byte[] run(String text, int[][] table) throws Exception {
                        System.out.println();
                        return text.getBytes("UTF-8");
                    }
                }""");

        String method = "run(java.lang.String,int[][])";
        assertTrue(facts.uses().contains(new CodeUse.Member(method, 4, "java.lang.System", "out")));
        assertTrue(facts.uses().contains(new CodeUse.Member(method, 5, "java.lang.String",
                "getBytes(java.lang.String)")));
        assertTrue(facts.uses().contains(new CodeUse.Member("<init>()", 2, "java.lang.Object", "<init>()")));
        assertEquals(5, facts.firstLineOf("java.lang.String"));
        assertEquals(0, facts.firstLineOf("java.lang.Thread"));
    }

    /** A method reference is a call too, although no call instruction names the method. */
    @Test
    void readsMethodReferences() throws IOException {
        ClassFacts facts = read("""
                class A {
                    java.util.function.Function<String, byte[]> run() {
                        return String::getBytes;
                    }
                }""");

        assertTrue(facts.uses().contains(new CodeUse.Member("run()", 4, "java.lang.String", "getBytes()")));
    }

    /** Strings come from code, from constants and from annotations, also from nested ones. */
    @Test
    void readsStringsEverywhere() throws IOException {
        ClassFacts facts = read("""
                @interface Names { String[] value(); Name inner() default @Name("x"); }
                @interface Name { String value(); }
                @Names(value = {"on.type", "second"}, inner = @Name("nested"))
                class A {
                    static final String CONSTANT = "in.constant";
                    @Name("on.field") int field;
                    @Name("on.method") String run() { return "in.code"; }
                }""");

        List<String> texts = facts.uses().stream().filter(CodeUse.Text.class::isInstance)
                .map(use -> ((CodeUse.Text) use).value()).toList();
        assertEquals(List.of("on.type", "second", "nested", "in.constant", "on.field", "on.method", "in.code"), texts);
    }

    /** Class literals are told apart from calls. */
    @Test
    void readsClassLiterals() throws IOException {
        ClassFacts facts = read("""
                class A {
                    Object run() {
                        return java.util.ArrayList.class;
                    }
                }""");

        assertTrue(facts.uses().contains(new CodeUse.ClassLiteral("run()", 4, "java.util.ArrayList")));
        assertEquals(4, facts.firstLineOf("java.util.ArrayList"));
    }

    /** Types that only stand in signatures, generics or arrays count as used. */
    @Test
    void findsTypesThatNoInstructionUses() throws IOException {
        ClassFacts facts = read("""
                class A {
                    java.util.List<java.util.Locale> generic;
                    java.util.Currency[] array(java.util.Map.Entry<String, Long> entry) { return null; }
                }""");

        assertTrue(facts.types().containsAll(List.of("java.util.Locale", "java.util.Currency", "java.util.Map$Entry",
                "java.lang.Long")));
    }

    /** A module without sources has no directory of classes. */
    @Test
    void aMissingDirectoryHasNoClasses() {
        assertEquals(List.of(), new ClassFileReader().readDirectory(directory.resolve("missing")));
    }

    /** A broken class file ends the analysis: skipping it would hide what is in it. */
    @Test
    void refusesAFileThatIsNotAClass() throws IOException {
        Files.writeString(directory.resolve("B.class"), "text");

        AnalysisException error = assertThrows(AnalysisException.class,
                () -> new ClassFileReader().readDirectory(directory));
        assertTrue(error.getMessage().contains("B.class"));
    }

    /** A class in the default package has an empty package name. */
    @Test
    void theDefaultPackageHasAnEmptyName() throws IOException {
        Path classes = Sources.compileOne(directory, "B.java", "class B { }");

        assertEquals("", new ClassFileReader().readDirectory(classes).getFirst().packageName());
    }
}
