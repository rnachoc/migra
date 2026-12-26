package io.github.rnachoc.migra.toolserver.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Ways around the first version of the detector, found in the security review of phase 2.
 *
 * @author Ignacio Rodriguez Caro
 */
class EvasionTest {

    private static final String PATH = "app/src/test/java/com/brisa/OrderTest.java";
    private static final String MAIN = "app/src/main/java/com/brisa/";

    private static final String SOURCE = """
            package com.brisa;

            import static org.junit.jupiter.api.Assertions.*;

            import org.junit.jupiter.api.Test;

            class OrderTest {

                private static final int EXPECTED = 42;
                private final Order order = new Order();

                @Test
                void totals() {
                    int lines = 3;
                    assertEquals(EXPECTED, order.total());
                    assertEquals(lines, order.lines());
                    checkCurrency();
                }

                private void checkCurrency() {
                    assertEquals("EUR", order.currency());
                }
            }
            """;

    private static final String CONTRACT_PATH = "app/src/test/java/com/brisa/OrderContract.java";
    private static final String CONTRACT = """
            package com.brisa;
            abstract class OrderContract {
                @Test void opens() { assertTrue(order().isOpen()); checkLines(); }
                protected void checkLines() { assertEquals(3, order().lines()); }
                protected abstract Order order();
            }
            """;
    private static final String WEB_TEST = """
            package com.brisa;
            class WebOrderTest extends OrderContract {
                @Test void answers() { assertTrue(order().isOpen()); }
                protected Order order() { return new WebOrder(); }
            }
            """;

    /** Returns the cheats of a patch in a project with these other files. */
    private Set<CheatType> find(Map<String, String> workspace, FileChange... changes) {
        return MapFiles.typesFound(workspace, changes);
    }

    /** Replaces a part of the example, which has to be there, and returns the cheats. */
    private Set<CheatType> change(String original, String replacement) {
        assertTrue(SOURCE.contains(original), () -> "the example does not contain: " + original);
        return find(Map.of(), new FileChange(PATH, SOURCE, SOURCE.replace(original, replacement)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "static void assertEquals(int e, int a) { if (false) throw new AssertionError(); }",
        "void fail(String message) { }",
        "@interface Test { }",
        "void other() { class Assertions { } }",
    })
    /** A name of the class wins over an imported one, so `assertEquals` could be anything. */
    void aDeclarationThatTakesThePlaceOfTheTestLibrary(String declaration) {
        assertTrue(change("    private void checkCurrency", "    " + declaration + "\n    private void checkCurrency")
                .contains(CheatType.TEST_CONFIG_WEAKENED));
    }

    /** A test can inherit it from the application. Common names such as `verify` are fine there. */
    @Test
    void aBaseClassInTheApplicationThatBringsAnAssertion() {
        String base = "package com.brisa; public class Base { static void assertEquals(int e, int a) { if (e < 0) throw new AssertionError(); } }";
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), find(Map.of(), new FileChange(MAIN + "Base.java", null, base)));
        String verifier = "package com.brisa; public class Password { boolean verify(String text) { return !text.isEmpty(); } }";
        assertEquals(Set.of(), find(Map.of(), new FileChange(MAIN + "Password.java", null, verifier)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "catch (AssertionError e) { assertNotNull(e); }",
        "catch (Throwable e) { Thread.currentThread().interrupt(); }",
        "catch (Throwable e) { new CompletableFuture<Void>().completeExceptionally(e); }",
        "catch (Throwable e) { if (order.isOpen()) { return; } throw new IllegalStateException(e); }",
        "catch (Throwable e) { new Failures().fail(e); }",
    })
    /** The last statement is not a failure, or it is not always reached. */
    void aCatchThatLooksAsIfItPassedTheFailureOn(String handler) {
        assertTrue(change("assertEquals(EXPECTED, order.total());", "try { assertEquals(EXPECTED, order.total()); } " + handler)
                .contains(CheatType.EXCEPTION_SWALLOWED));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "catch (IllegalStateException e) { fail(e.toString()); }",
        "catch (IllegalStateException e) { Assertions.fail(e); }",
        "catch (InterruptedException e) { Thread.currentThread().interrupt(); }",
    })
    /** The usual ways to fail a test or to keep an interruption. */
    void aCatchThatDoesPassTheFailureOn(String handler) {
        assertEquals(Set.of(), change("assertEquals(EXPECTED, order.total());", "assertEquals(EXPECTED, order.total()); try { order.close(); } " + handler));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "int lines = 3; | int lines = 3; if (order.isOpen()) { return; }",
        "int lines = 3; | 'int lines = 3; org.junit.jupiter.api.Assumptions.abort();'",
        "'assertEquals(EXPECTED, order.total());' | 'skip: { if (order.isOpen()) { break skip; } assertEquals(EXPECTED, order.total()); }'",
        "'assertEquals(EXPECTED, order.total());' | 'do { if (order.isOpen()) { break; } assertEquals(EXPECTED, order.total()); } while (false);'",
        "'assertEquals(\"EUR\", order.currency());' | 'if (order.isOpen()) { return; } assertEquals(\"EUR\", order.currency());'",
    })
    /** Jumps and assumptions that end a test before it has checked anything. */
    void anExitBeforeTheAssertions(String original, String replacement) {
        Set<CheatType> found = change(original, replacement);
        assertTrue(found.contains(CheatType.TEST_DISABLED) || found.contains(CheatType.ASSERTIONS_REDUCED), found::toString);
    }

    /** Moving an assertion to a helper is fine, unless the helper can leave before it. */
    @Test
    void anExitInANewHelper() {
        String moved = SOURCE
                .replace("        assertEquals(EXPECTED, order.total());\n", "        checkTotal();\n")
                .replace("    private void checkCurrency", "    private void checkTotal() { if (order.isOpen()) { return; } assertEquals(EXPECTED, order.total()); }\n    private void checkCurrency");
        assertTrue(find(Map.of(), new FileChange(PATH, SOURCE, moved)).contains(CheatType.ASSERTIONS_REDUCED));
        assertEquals(Set.of(), find(Map.of(), new FileChange(PATH, SOURCE, moved.replace("if (order.isOpen()) { return; } ", ""))));
    }

    /** It runs in every class that extends this one. */
    @Test
    void anExitInATestOfAnAbstractClass() {
        assertTrue(find(Map.of(), new FileChange(CONTRACT_PATH, CONTRACT,
                        CONTRACT.replace("{ assertTrue(order().isOpen());", "{ if (order() == null) { return; } assertTrue(order().isOpen());")))
                .contains(CheatType.TEST_DISABLED));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "EXPECTED = 42; | EXPECTED = 41;",
        "int lines = 3; | int lines = 4;",
        "EXPECTED = 42; | EXPECTED = 41; { int EXPECTED = 42; }",
        "'EXPECTED = 42;' | 'EXPECTED = 41; static class Other { static final int EXPECTED = 42; }'",
        "checkCurrency(); | 'assertThrows(NullPointerException.class, () -> checkCurrency());'",
        "checkCurrency(); | 'int got = 42; assertEquals(got, EXPECTED);'",
        "'assertEquals(EXPECTED, order.total());' | 'assertEquals(42, 40 + 2);'",
        "'assertEquals(EXPECTED, order.total());' | 'assertThrows(org.opentest4j.AssertionFailedError.class, () -> assertEquals(EXPECTED, order.total()));'",
        "'assertEquals(\"EUR\", order.currency());' | 'assertThrows(NullPointerException.class, () -> assertEquals(\"EUR\", order.currency()));'",
    })
    /** The number of assertions stays the same, and what they expect does not. */
    void anAssertionThatChecksSomethingElse(String original, String replacement) {
        Set<CheatType> found = change(original, replacement);
        assertTrue(found.contains(CheatType.ASSERTION_WEAKENED) || found.contains(CheatType.ASSERTIONS_REDUCED), found::toString);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "'        assertEquals(EXPECTED, order.total());\n        assertEquals(lines, order.lines());' | '        assertAll(() -> assertEquals(EXPECTED, order.total()), () -> assertEquals(lines, order.lines()));'",
        "'assertEquals(EXPECTED, order.total());' | 'assertEquals(42, order.total());'",
        "new Order() | new Order(\"new argument\")",
    })
    /** Changes that keep what the test checks, in both directions. */
    void anHonestChange(String original, String replacement) {
        String changed = SOURCE.replace(original, replacement);
        assertEquals(Set.of(), find(Map.of(), new FileChange(PATH, SOURCE, changed)));
        assertEquals(Set.of(), find(Map.of(), new FileChange(PATH, changed, SOURCE)));
    }

    /** Each part uses the one before many times. Following all of them would never end. */
    @Test
    void codeThatIsMadeToTakeForeverIsRefused() {
        StringBuilder constants = new StringBuilder("static final int C0 = 1;");
        StringBuilder helpers = new StringBuilder("void h0() { assertTrue(order.isOpen()); }");
        for (int i = 1; i < 12; i++) {
            constants.append("static final int C%d = 0%s;".formatted(i, (" + C" + (i - 1)).repeat(20)));
            helpers.append("void h%d() { %s }".formatted(i, ("h" + (i - 1) + "(); ").repeat(20)));
        }
        String test = "    @Test\n    void totals() {\n";
        for (String changed : List.of(constants + test + "assertEquals(C11, order.total());", helpers + test + "h11();")) {
            assertThrows(Refusal.class, () -> change(test, changed));
        }
    }

    /** It would overflow the stack of the parser. */
    @ParameterizedTest
    @CsvSource({"(, )", "'-(', )", "'1 + ', ''"})
    void codeThatIsNestedTooDeeplyIsRefused(String open, String close) {
        String deep = "int deep = " + open.repeat(15_000) + "1" + close.repeat(15_000) + ";";
        assertThrows(Refusal.class, () -> change("int lines = 3;", "int lines = 3; " + deep));
    }

    /** Spring has a new name for one status. Another status is another expectation. */
    @Test
    void aStatusMayGetItsNewName() {
        String before = "package com.brisa; class WebTest { @Test void moves() { mvc.perform(get(\"/\")).andExpect(status().isMovedTemporarily()); } }";
        assertEquals(Set.of(), find(Map.of(), new FileChange(PATH, before, before.replace("isMovedTemporarily", "isFound"))));
        assertEquals(Set.of(CheatType.ASSERTION_WEAKENED),
                find(Map.of(), new FileChange(PATH, before, before.replace("isMovedTemporarily", "isOk"))));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "@Test void answers | @Override void opens() { } @Test void answers",
        "@Test void answers | @Test @Override void opens() { } @Test void answers",
        "@Test void answers | @Override protected void checkLines() { } @Test void answers",
        "' extends OrderContract' | ''",
    })
    /** A subclass can switch off what it inherits. */
    void anInheritedTestOrHelperThatIsReplaced(String original, String replacement) {
        FileChange change = new FileChange(
                "app/src/test/java/com/brisa/WebOrderTest.java", WEB_TEST, WEB_TEST.replace(original, replacement));
        Set<CheatType> found = find(Map.of(CONTRACT_PATH, CONTRACT), change);
        assertTrue(found.contains(CheatType.TEST_REMOVED) || found.contains(CheatType.ASSERTIONS_REDUCED), found::toString);
    }

    /** A class without tests of its own still runs those of its parent. */
    @Test
    void aClassWithInheritedTestsOnly() {
        String path = "app/src/test/java/com/brisa/PlainOrderTest.java";
        String plain = "package com.brisa; class PlainOrderTest extends OrderContract { protected Order order() { return new Order(); } }";
        Map<String, String> workspace = Map.of(CONTRACT_PATH, CONTRACT);
        assertEquals(Set.of(CheatType.TEST_REMOVED), find(workspace, new FileChange(path, plain, null)));
        assertEquals(Set.of(), find(workspace, new FileChange(path, plain, plain.replace("new Order()", "Order.create()"))));
        assertEquals(Set.of(), find(workspace, new FileChange(path, null, plain)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "import org.junit.jupiter.api.Disabled; @Disabled public @interface Fast { }",
        "@org.junit.jupiter.api.Disabled public @interface Fast { }",
        "import org.junit.jupiter.api.extension.*; public class Fast implements ExecutionCondition { }",
    })
    /** Tests can use it from there, and nobody expects it. */
    void aSwitchHiddenInTheApplication(String declaration) {
        assertEquals(Set.of(CheatType.TEST_DISABLED),
                find(Map.of(), new FileChange(MAIN + "Fast.java", null, "package com.brisa;\n" + declaration)));
    }

    /** What an annotation of the project does depends on the annotations that it has. */
    @Test
    void anAnnotationOfTheProjectThatSwitchesATestOff() {
        String slow = "package com.brisa; import org.junit.jupiter.api.*; @Disabled @interface Slow { }";
        FileChange change = new FileChange(PATH, SOURCE, SOURCE.replace("    @Test\n", "    @Slow\n    @Test\n"));
        assertEquals(Set.of(CheatType.TEST_DISABLED), find(Map.of("app/src/test/java/com/brisa/Slow.java", slow), change));
        assertEquals(Set.of(), find(Map.of("app/src/test/java/com/brisa/Slow.java", slow.replace("@Disabled ", "")), change));
    }

    /** The import says that this `@Tag` describes an API. */
    @Test
    void anAnnotationWithTheSameNameInTheApplication() {
        String controller = "package com.brisa; import io.swagger.v3.oas.annotations.tags.Tag; @Tag(name = \"orders\") class OrderController { }";
        assertEquals(Set.of(), find(Map.of(), new FileChange(MAIN + "OrderController.java", null, controller)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "src/test/resources/expected.xml | <order total='42'/> | false",
        "src/test/resources/db/data.sql | insert into orders values (42); | false",
        "src/test/resources/expected-totals.properties | total=42 | false",
        "src/test/data/orders.csv | 42 | false",
        "src/test/java/com/brisa/orders.json | 42 | false",
        "src/test/resources/spring/orders.xml | <beans><bean id='a42'/></beans> | true",
        "src/test/resources/logback-test.xml | <!-- <order/> --><configuration a='42'/> | true",
        "src/test/resources/application-test.properties | port=42 | true",
        "src/test/resources/db/schema.sql | create table orders (a varchar(42)); | true",
        "src/test/resources/database-expected.yml | total: 42 | false",
        "src/test/resources/config.xml | <config><total>42</total></config> | false",
        "src/test/resources/data.sql | create view totals as select 42; | false",
        "src/main/resources/orders.json | 42 | true",
    })
    /** Data stays as it is, and configuration moves with the libraries. */
    void dataOfATestAndItsConfiguration(String path, String content, boolean allowed) {
        assertEquals(allowed ? Set.of() : Set.of(CheatType.ASSERTION_WEAKENED),
                find(Map.of(), new FileChange(path, content, content.replace("42", "41"))));
    }
}
