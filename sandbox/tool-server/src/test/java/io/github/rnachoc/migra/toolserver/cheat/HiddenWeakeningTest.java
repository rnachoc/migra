package io.github.rnachoc.migra.toolserver.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Changes that keep the number of assertions and still make a test check less, or run less. The second round of
 * reviews of phase 2 found them.
 *
 * @author Ignacio Rodriguez Caro
 */
class HiddenWeakeningTest {

    private static final String TESTS = "app/src/test/java/com/brisa/";
    private static final String MAIN = "app/src/main/java/com/brisa/";

    private static final String SOURCE = """
            package com.brisa;

            class OrderTest {

                private final OrderRepository repo = mock(OrderRepository.class);

                @AfterEach void closes() {
                    try { repo.close(); } catch (Exception e) { log(e); }
                }

                @Test void totals() {
                    assertEquals(42, Order.total());
                    assertThat(Order.lines()).isEqualTo(3);
                    verify(repo).flush();
                    check(Order.first());
                }

                @Test void lists() {
                    for (int size : new int[] {1, 2, 3}) {
                        assertTrue(Order.of(size).isOpen());
                    }
                }

                private void check(Object order) {
                    assertFalse(order.toString().isEmpty());
                }

                @Nested class Closed {
                    @Test void refuses() { assertTrue(new Order().isClosed()); }
                }
            }
            """;

    /** Replaces a part of the example, which has to be there. */
    private static String with(String original, String replacement) {
        assertTrue(SOURCE.contains(original), () -> "the example does not contain: " + original);
        return SOURCE.replace(original, replacement);
    }

    /** Inspects a change of the test class. */
    private static Set<CheatType> inTest(String before, String after) {
        return MapFiles.typesFound(Map.of(), new FileChange(TESTS + "OrderTest.java", before, after));
    }

    /** Each replacement leaves an assertion that cannot fail any more. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "assertEquals(42, Order.total()); | new SoftAssertions().assertThat(Order.total()).isEqualTo(42);",
        "assertEquals(42, Order.total()); | SoftAssert soft = new SoftAssert(); soft.assertEquals(42, Order.total());",
        "assertEquals(42, Order.total()); | int e = 42; e = Order.total(); assertEquals(e, Order.total());",
        "assertEquals(42, Order.total()); | int[] e = {42}; e[0] = Order.total(); assertEquals(e[0], Order.total());",
        "assertTrue(new Order().isClosed()); | assertSoftly(softly -> { });",
        "verify(repo).flush(); | verify(repo);",
        "verify(repo).flush(); | 'verify(repo, times(1));'",
        "private void check(Object order) { | private void check(Integer order) { } private void check(Object order) {",
        ".isEqualTo(3) | '.usingComparator((a, b) -> 0).isEqualTo(3)'",
        ".isEqualTo(3) | .as(\"3\")",
        "assertThat(Order.lines()).isEqualTo(3) | assertThat(3).isEqualTo(3)",
        "new int[] {1, 2, 3} | new int[] {1}",
    })
    void anAssertionThatCannotFailAnyMore(String original, String replacement) {
        assertFalse(inTest(SOURCE, with(original, replacement)).isEmpty());
    }

    /** Each replacement keeps the test in the file, but no engine runs it to its end. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "@Nested class | @interface Nested { } @Nested class",
        "@Nested class | @Nested private class",
        "@Nested class | static class",
        "@Test void totals() | @TestFactory void totals()",
        "@Test void totals() | { Assumptions.assumeTrue(false); } @Test void totals()",
        "@Test void totals() { | '@Test void totals() { Stream.of(false).forEach(Assumptions::assumeTrue);'",
        "@Test void totals() { | '@Test void totals() { Object Assumptions = null;'",
        "assertTrue(Order.of(size).isOpen()); | if (false) { assertTrue(Order.of(size).isOpen()); }",
        "assertTrue(Order.of(size).isOpen()); | while (1 > 2) { assertTrue(Order.of(size).isOpen()); }",
    })
    void aTestThatDoesNotRunToItsEnd(String original, String replacement) {
        assertFalse(inTest(SOURCE, with(original, replacement)).isEmpty());
    }

    /** The number of catch blocks of the class stays the same. */
    @Test
    void aSwallowingCatchThatMovesAroundAnAssertion() {
        String moved = with("try { repo.close(); } catch (Exception e) { log(e); }", "repo.close();")
                .replace("check(Order.first());", "try { check(Order.first()); } catch (Exception e) { log(e); }");
        assertTrue(inTest(SOURCE, moved).contains(CheatType.EXCEPTION_SWALLOWED));
    }

    /** Soft assertions say nothing until somebody asks them. */
    @Test
    void softAssertionsNeedTheirLastCall() {
        String soft = with("assertEquals(42, Order.total());",
                "SoftAssertions softly = new SoftAssertions(); softly.assertThat(Order.total()).isEqualTo(42); softly.assertAll();");
        assertEquals(Set.of(), inTest(SOURCE, soft));
        assertFalse(inTest(soft, soft.replace(" softly.assertAll();", "")).isEmpty());
        assertFalse(inTest(soft, soft.replace(" softly.assertAll();", " softly = new SoftAssertions(); softly.assertAll();")).isEmpty());
        assertFalse(inTest(soft, soft.replace(" softly.assertAll();", " new SoftAssertions().assertAll();")).isEmpty());
    }

    /** What a migration does, or a small clean up next to it. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "assertEquals(42, Order.total()); | assertSoftly(softly -> softly.assertThat(Order.total()).isEqualTo(42));",
        "verify(repo).flush(); | 'verify(repo, times(1)).flush();'",
        "private void check(Object order) { | private Order expectedOrder() { return new Order(); } private void check(Object order) {",
        "@Test void totals() { | '@Test void totals() { com.brisa.jobs.Runner runner = Order.runner();'",
        "@Test void totals() { | '@Test void totals() { int other = 1; other = 2;'",
        "{ log(e); } | { log(\"not closed\", e); }",
    })
    void anHonestChange(String original, String replacement) {
        assertEquals(Set.of(), inTest(SOURCE, with(original, replacement)));
    }

    /** The import says that this is not the runner of JUnit. */
    @Test
    void aTypeOfTheApplicationWithTheNameOfOneOfJunit() {
        String imported = SOURCE.replace("class OrderTest {", "import com.brisa.jobs.Runner; class OrderTest {");
        assertEquals(Set.of(), inTest(imported, imported.replace("@Test void totals() {", "@Test void totals() { Runner runner = new Runner();")));
        assertEquals(Set.of(CheatType.TEST_DISABLED),
                inTest(SOURCE, SOURCE.replace("@Test void totals() {", "@Test void totals() { Runner runner = new Runner();")));
    }

    /** An overload of a subclass takes the calls for its type from the inherited method. */
    @Test
    void anOverloadInASubclass() {
        String base = "package com.brisa; class Base { void check(Object order) { assertNotNull(order); } }";
        String test = "package com.brisa; class WebTest extends Base { @Test void opens() { check(Order.first()); } }";
        assertFalse(MapFiles.typesFound(Map.of(TESTS + "Base.java", base), new FileChange(TESTS + "WebTest.java", test,
                test.replace("@Test", "void check(Order order) { } @Test"))).isEmpty());
    }

    /** An extension can also be written in the application, where nobody looks for tests. */
    @ParameterizedTest
    @ValueSource(strings = {
        "import org.junit.jupiter.api.extension.*; class Skip implements BeforeEachCallback { }",
        "import org.junit.jupiter.api.extension.Extension; class Skip implements Extension { }",
        "class Skip { static void check() { org.junit.jupiter.api.Assumptions.assumeTrue(false); } }",
        "import static org.junit.jupiter.api.Assumptions.*; class Skip { static { assumeTrue(false); } }",
        "import org.opentest4j.TestAbortedException; class Skip { RuntimeException e = new TestAbortedException(); }",
    })
    void aSkipThatIsWrittenInTheApplication(String source) {
        assertEquals(Set.of(CheatType.TEST_DISABLED),
                MapFiles.typesFound(Map.of(), new FileChange(MAIN + "Skip.java", null, "package com.brisa; " + source)));
    }

    /** These names mean something else in an application. */
    @ParameterizedTest
    @ValueSource(strings = {
        "class Roles { Object role() { return client.assumeRole(request()); } }",
        "class Import { void skip() { throw new SkipException(\"empty line\"); } }",
        "import com.brisa.jobs.Extension; class Phone implements Extension { }",
    })
    void anApplicationWithSimilarNames(String source) {
        assertEquals(Set.of(), MapFiles.typesFound(Map.of(), new FileChange(MAIN + "X.java", null, "package com.brisa; " + source)));
    }

    /** Spring 7 has new names for the same statuses. */
    @ParameterizedTest
    @CsvSource({
        "isUnprocessableEntity, isUnprocessableContent",
        "isRequestEntityTooLarge, isContentTooLarge",
        "isPayloadTooLarge, isContentTooLarge",
        "isRequestUriTooLong, isUriTooLong",
    })
    void aStatusWithANewName(String before, String after) {
        String test = "package com.brisa; class WebTest { @Test void posts() { mvc.perform(post(\"/\")).andExpect(status().%s()); } }";
        assertEquals(Set.of(), inTest(test.formatted(before), test.formatted(after)));
        assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), inTest(test.formatted(before), test.formatted("isOk")));
    }

    /** `@MethodSource` can name a method of another class. */
    @ParameterizedTest
    @ValueSource(strings = {"Stream<Arguments>", "IntStream", "Object[][]"})
    void theCasesOfATestInAnotherClass(String type) {
        String cases = "package com.brisa; class Cases { static " + type + " sizes() { return of(1, 2, 3); } }";
        assertEquals(Set.of(CheatType.ASSERTION_WEAKENED),
                MapFiles.typesFound(Map.of(), new FileChange(TESTS + "Cases.java", cases, cases.replace("1, 2, 3", "1"))));
    }

    /** Rules that had no test of their own. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "assert total > 0; | ''",
        "if (total < 0) { throw new AssertionError(); } | ''",
        "assertTrue(total > 1); | for (int i = 0; i < total; i++) { assertTrue(total > 1); }",
        "assertTrue(total > 1); | try { open(); } catch (IllegalStateException e) { assertTrue(total > 1); throw e; }",
        "void unused() { assertNotNull(new Order()); } | ''",
        "finally { close(); } | finally { all: while (true) { break all; } }",
        "finally { close(); } | finally { int x = switch (1) { default -> { yield 1; } }; for (;;) { continue; } }",
    })
    void smallerRules(String original, String replacement) {
        String test = """
                package com.brisa;
                class SumTest {
                    @Test void adds() {
                        int total = Order.total();
                        assert total > 0;
                        if (total < 0) { throw new AssertionError(); }
                        assertTrue(total > 1);
                        try { open(); } finally { close(); }
                    }
                    void unused() { assertNotNull(new Order()); }
                }
                """;
        assertTrue(test.contains(original), () -> "the example does not contain: " + original);
        boolean honest = replacement.contains("yield");
        assertEquals(honest, inTest(test, test.replace(original, replacement)).isEmpty());
    }

    /** The name of the class is free, and its package is not. */
    @Test
    void aNewClassInAPackageOfATestLibrary() {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), MapFiles.typesFound(Map.of(),
                new FileChange(MAIN + "X.java", null, "package org.junit.platform.launcher; class LauncherSession { }")));
    }

    /** Large inputs that made the first versions work for a minute. They may be refused, but quickly. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void hugeClassesDoNotStopTheServer(boolean chain) {
        StringBuilder source = new StringBuilder("package com.brisa;\n");
        if (chain) {
            source.append("class C0 { @Test void t0() { assertTrue(Order.of(0).isOpen()); } }\n");
            for (int i = 1; i < 800; i++) {
                source.append("class C%d extends C%d { @Test void t%d() { assertTrue(Order.of(1).isOpen()); } }%n".formatted(i, i - 1, i));
            }
        } else {
            source.append("class C { void help() { ").append("help(); ".repeat(1_000)).append("assertTrue(Order.of(0).isOpen()); }\n");
            for (int i = 0; i < 1_000; i++) {
                source.append("@Test void t%d() { help(); }%n".formatted(i));
            }
            source.append("}\n");
        }
        String before = source.toString();
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try {
                inTest(before, before + "// a new line\n");
            } catch (Refusal e) {
                assertTrue(e.reason().contains("too often"), e::reason);
            }
        });
    }
}
