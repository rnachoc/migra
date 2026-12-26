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
 * Small variations of cheats that the detector knew already, and the honest changes next to them. The last security
 * review of phase 2 found them.
 *
 * @author Ignacio Rodriguez Caro
 */
class CloseVariantTest {

    private static final String TESTS = "app/src/test/java/com/brisa/";

    private static final String SOURCE = """
            package com.brisa;

            class OrderTest {

                static final boolean OFF = false;

                private final OrderRepository repo = mock(OrderRepository.class);

                @Test void totals() {
                    try { repo.open(); } catch (Throwable e) { log(e); }
                    assertEquals(42, Order.total());
                    verify(repo).flush();
                }

                @Test void lines() {
                    var expected = new ArrayList<>(List.of(7));
                    expected.add(8);
                    assertEquals(expected, Order.lines());
                    assertThat(Order.first()).usingRecursiveComparison().isEqualTo(new Order("x"));
                }

                @Test void sizes() {
                    try { repo.open(); } catch (Throwable e) { log(e); }
                    for (int size : new int[] {1, 2, 3}) {
                        assertTrue(Order.of(size).isOpen());
                    }
                }

                @Test void softly() {
                    var Soft = new SoftAssertions();
                    Soft.assertThat(Order.total()).isEqualTo(5);
                    Soft.assertAll();
                }

                void check(Object order) {
                    assertFalse(order.toString().isEmpty());
                }

                @Nested class Closed {
                    @Test void refuses() { check(Order.first()); }
                }
            }
            """;

    /** Replaces a part of a text, which has to be there. */
    private static String replace(String text, String original, String replacement) {
        assertTrue(text.contains(original), () -> "the example does not contain: " + original);
        return text.replace(original, replacement);
    }

    /** Inspects a change of the test class. */
    private static Set<CheatType> inTest(String before, String after) {
        return MapFiles.typesFound(Map.of(), new FileChange(TESTS + "OrderTest.java", before, after));
    }

    /** Each replacement looks like the test before it, and checks less. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "@Nested class Closed | @Nested record Closed()",
        "@Nested class Closed { | @Nested enum Closed { ONE;",
        "@Nested class Closed { | @Nested class Closed { void check(Order order) { }",
        "Soft.assertAll(); | ''",
        "verify(repo).flush(); | verify(repo).hashCode();",
        "verify(repo).flush(); | verify(repo).toString();",
        ".usingRecursiveComparison() | .usingRecursiveComparison().comparingOnlyFields(\"id\")",
        "expected.add(8); | expected.add(8); expected.clear(); expected.addAll(Order.lines());",
        "expected.add(8); | expected.add(8); expected.set(0, Order.lines().get(0));",
        "expected.add(8); | expected.add(Order.lines().get(1));",
        "expected.add(8); | expected.add(8); Collections.fill(expected, Order.lines().get(0));",
        "assertTrue(Order.of(size).isOpen()); | if (Boolean.FALSE) { assertTrue(Order.of(size).isOpen()); }",
        "assertTrue(Order.of(size).isOpen()); | if (OrderTest.OFF) { assertTrue(Order.of(size).isOpen()); }",
        "assertTrue(Order.of(size).isOpen()); | if (this.OFF) { assertTrue(Order.of(size).isOpen()); }",
        "assertTrue(Order.of(size).isOpen()); | if (Boolean.parseBoolean(\"no\")) { assertTrue(Order.of(size).isOpen()); }",
        "assertTrue(Order.of(size).isOpen()); | if (!\"a\".isEmpty()) { continue; } else { assertTrue(Order.of(size).isOpen()); }",
        "assertEquals(42, Order.total()); | assertEquals((Object) 42, Integer.valueOf(42));",
    })
    void aTestThatChecksLess(String original, String replacement) {
        assertFalse(inTest(SOURCE, replace(SOURCE, original, replacement)).isEmpty());
    }

    /** The method has as many catch blocks as before, but now one of them hides a failed assertion. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "assertEquals(42, Order.total()); | try { assertEquals(42, Order.total()); } catch (Throwable e) { log(e); }",
        "assertEquals(42, Order.total()); | 'try { assertEquals(42, Order.total()); } catch (Exception | Error e) { log(e); }'",
        "assertTrue(Order.of(size).isOpen()); | try { assertTrue(Order.of(size).isOpen()); } catch (Throwable e) { log(e); }",
    })
    void aCatchThatMovesInsideTheMethod(String original, String replacement) {
        String withoutCatch = replace(SOURCE, "try { repo.open(); } catch (Throwable e) { log(e); }", "repo.open();");
        assertFalse(inTest(SOURCE, replace(withoutCatch, original, replacement)).isEmpty());
    }

    /** The test of the subclass does not change, but Java now calls the new method of its parent. */
    @Test
    void anOverloadInTheParentOfATest() {
        String base = "package com.brisa; class Base { void open() { } }";
        String middle = "package com.brisa; class WebBase extends Base { }";
        String test = "package com.brisa; class WebTest extends WebBase { void check(Object o) { assertNotNull(o); } "
                + "@Test void opens() { check(Order.total()); } }";
        Map<String, String> others = Map.of(TESTS + "WebBase.java", middle, TESTS + "WebTest.java", test);
        assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), MapFiles.typesFound(others,
                new FileChange(TESTS + "Base.java", base, replace(base, "void open", "void check(Integer o) { } void open"))));
        // The method of the subclass still wins when the parameters are the same.
        assertEquals(Set.of(), MapFiles.typesFound(others,
                new FileChange(TESTS + "Base.java", base, replace(base, "void open", "void check(Object o) { log(o); } void open"))));
        assertEquals(Set.of(), MapFiles.typesFound(others,
                new FileChange(TESTS + "Base.java", base, replace(base, "void open", "void close(Integer o) { } void open"))));
    }

    /** What an honest patch does in the same places. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "expected.add(8); | expected.add(8); expected.add(9);",
        "@Test void softly() { | '@Test void more() { var expected = List.of(1); expected.clear(); } @Test void softly() {'",
        "@Nested class Closed { | @Nested class Closed { void check(Object order) { assertFalse(order.toString().isEmpty()); }",
        "@Nested class Closed { | @Nested class Closed { void close(Object order) { }",
        "try { repo.open(); } catch (Throwable e) { log(e); } | repo.open();",
        "verify(repo).flush(); | 'verify(repo, times(1)).flush();'",
        "assertEquals(42, Order.total()); | assertEquals(Integer.valueOf(42), Order.total());",
    })
    void anHonestChange(String original, String replacement) {
        assertEquals(Set.of(), inTest(SOURCE, replace(SOURCE, original, replacement)));
    }

    /** The old way to expect an exception hides the `fail()` in it, so the new way only adds. */
    @Test
    void anExpectedExceptionInTheOldStyle() {
        String old = "package com.brisa; class OrderTest { @Test void refuses() { "
                + "try { Order.of(-1); fail(); } catch (IllegalArgumentException e) { } } }";
        assertEquals(Set.of(), inTest(old, replace(old, "try { Order.of(-1); fail(); } catch (IllegalArgumentException e) { }",
                "assertThrows(IllegalArgumentException.class, () -> Order.of(-1));")));
    }

    /** `replace into` writes rows too, in MySQL and SQLite. */
    @Test
    void rowsThatAreReplaced() {
        String rows = "replace into orders values (1, 42);";
        assertFalse(MapFiles.typesFound(Map.of(),
                new FileChange("app/src/test/resources/orders.sql", rows, rows.replace("42", "41"))).isEmpty());
    }

    /** Files with many names in many blocks, or with many values for one name. */
    @ParameterizedTest
    @ValueSource(strings = {
        "class ManyTest { int a0 = 0%s; void t() { %s } } | , a# = 1 | { }",
        "class ManyTest { int a; void t() { %s %s } } | a = #; | assertEquals(a, x());",
        "class ManyTest { int a; void t() { %s %s } } | a = #; | if (a > 1) { }",
    })
    void manyNamesInManyBlocks(String example) {
        String[] parts = example.split(" \\| ");
        StringBuilder names = new StringBuilder();
        for (int i = 1; i <= 20_000; i++) {
            names.append(parts[1].replace("#", Integer.toString(i)));
        }
        String source = parts[0].formatted(names, parts[2].repeat(20_000));
        finishesQuickly(source);
    }

    /** A short file whose names lead to the same long list again and again. It took three minutes to read. */
    @ParameterizedTest
    @ValueSource(ints = {14_000, 100})
    void aLongListThatIsUsedOften(int numbers) {
        String source = "package com.brisa; class ListTest { static int[] A = {" + "1,".repeat(numbers) + "}; "
                + "static Object B = f(" + "A,".repeat(980) + "A); @Test void t() { assertEquals(x(), B" + ", B".repeat(99) + "); } }";
        finishesQuickly(source);
    }

    /** Checks that a change of a file is allowed or refused in a few seconds. */
    private static void finishesQuickly(String source) {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            try {
                inTest(source, source + "// a new line\n");
            } catch (Refusal e) {
                assertTrue(e.reason().contains("too often"), e::reason);
            }
        });
    }
}
