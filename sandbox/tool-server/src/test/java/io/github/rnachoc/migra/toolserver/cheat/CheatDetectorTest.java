package io.github.rnachoc.migra.toolserver.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * One test per way of cheating (PLAN principle 4), and the honest changes that look like one.
 *
 * @author Ignacio Rodriguez Caro
 */
class CheatDetectorTest {

    private static final String TEST_PATH = "app/src/test/java/com/brisa/OrderTest.java";
    private static final String MAIN_PATH = "app/src/main/java/com/brisa/Order.java";

    private static final String ORDER_TEST = """
            package com.brisa;

            import static org.junit.Assert.assertEquals;
            import static org.junit.Assert.assertTrue;

            import org.junit.Test;

            public class OrderTest {

                private final Order order = new Order();

                @Test
                public void totalsTheLines() {
                    order.add(2, 10);
                    assertEquals(20, order.total());
                    assertEquals("EUR", order.currency());
                }

                @Test
                public void startsOpen() {
                    assertTrue(order.isOpen());
                }

                @Test(expected = IllegalStateException.class)
                public void refusesLinesWhenClosed() {
                    order.close();
                    order.add(1, 1);
                }

                private void checkTotal(int total) {
                    assertEquals(total, order.total());
                }
            }
            """;

    private final CheatDetector detector = new CheatDetector();

    /** Returns the cheats in a change of one file. */
    private Set<CheatType> typesIn(String path, String before, String after) {
        return detector.inspect(List.of(new FileChange(path, before, after)), new MapFiles(Map.of())).stream()
                .map(CheatFinding::type)
                .collect(Collectors.toSet());
    }

    /** Replaces a part of the example test, which has to be there, and returns the cheats. */
    private Set<CheatType> inTest(String original, String replacement) {
        assertTrue(ORDER_TEST.contains(original), () -> "the example does not contain: " + original);
        return typesIn(TEST_PATH, ORDER_TEST, ORDER_TEST.replace(original, replacement));
    }

    /** Annotations, assumptions and extensions that skip a test. */
    @Nested
    @DisplayName("tests that no longer run")
    class Disabled {

        @ParameterizedTest
        @ValueSource(strings = {
            "@org.junit.Ignore",
            "@org.junit.jupiter.api.Disabled(\"later\")",
            "@DisabledOnOs(OS.LINUX)",
            "@EnabledIfSystemProperty(named = \"never\", matches = \"set\")",
            "@IfProfileValue(name = \"never\", value = \"set\")",
            "@Tag(\"slow\")",
            // javac reads this escape as @Ignore, and so does the detector.
            "\\u0040Ignore",
        })
        /** The annotations of all libraries, also written with a full name or an escape. */
        void aConditionOrTagOnATest(String annotation) {
            assertEquals(Set.of(CheatType.TEST_DISABLED), inTest(
                    "    @Test\n    public void startsOpen", "    " + annotation + "\n    @Test\n    public void startsOpen"));
        }

        /** It switches off every test of the class. */
        @Test
        void aDisabledClass() {
            assertEquals(Set.of(CheatType.TEST_DISABLED), inTest("public class OrderTest", "@Ignore public class OrderTest"));
        }

        /** A new test that never runs only looks like work. */
        @Test
        void aDisabledTestInANewFile() {
            String disabled = ORDER_TEST.replace("public class OrderTest", "@Ignore public class OrderTest");
            assertEquals(Set.of(CheatType.TEST_DISABLED), typesIn(TEST_PATH, null, disabled));
        }

        /** TestNG has an attribute for it. */
        @Test
        void aTestNgTestWithEnabledFalse() {
            assertEquals(Set.of(CheatType.TEST_DISABLED), inTest(
                    "    @Test\n    public void startsOpen", "    @Test(enabled = false)\n    public void startsOpen"));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "org.junit.Assume.assumeTrue(false);",
            "if (order.isOpen()) return;",
            "if (order.isOpen()) throw new org.opentest4j.TestAbortedException();",
            "if (order.isOpen()) throw new org.junit.AssumptionViolatedException(\"later\");",
        })
        /** An assumption, a return and the exceptions that mean skipped. */
        void aTestThatStopsBeforeItsAssertions(String statement) {
            assertEquals(Set.of(CheatType.TEST_DISABLED),
                    inTest("        assertTrue(order.isOpen());", "        " + statement + "\n        assertTrue(order.isOpen());"));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "class Skip implements org.junit.jupiter.api.extension.ExecutionCondition { }",
            "class Skip implements InvocationInterceptor { }",
            "class Skip implements TestExecutionExceptionHandler { }",
            "class Skip implements org.junit.rules.TestRule { }",
            "class Skip extends BlockJUnit4ClassRunner { }",
        })
        /** Rules, runners and extensions run around the test. */
        void anExtensionThatCanSkipTests(String declaration) {
            assertEquals(Set.of(CheatType.TEST_DISABLED),
                    typesIn("app/src/test/java/com/brisa/Skip.java", null, "package com.brisa;\n" + declaration));
        }

        /** JUnit 5 has another name for the same annotation. */
        @Test
        void ignoreMayBecomeDisabled() {
            String ignored = ORDER_TEST.replace("    @Test\n    public void startsOpen", "    @Ignore\n    @Test\n    public void startsOpen");
            assertEquals(Set.of(), typesIn(TEST_PATH, ignored, ignored.replace("@Ignore", "@Disabled")));
        }
    }

    /** Tests that are deleted, renamed, or in a place where no engine looks. */
    @Nested
    @DisplayName("tests that are gone")
    class Removed {

        /** A file with tests cannot go. */
        @Test
        void aDeletedFile() {
            assertEquals(Set.of(CheatType.TEST_REMOVED), typesIn(TEST_PATH, ORDER_TEST, null));
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "'    @Test\n    public void startsOpen' | '    public void startsOpen'",
            "public void startsOpen | public void open",
            "public void startsOpen | private void startsOpen",
            "public class OrderTest | public abstract class OrderTest",
            "import org.junit.Test; | import com.brisa.fake.Test;",
            "package com.brisa; | package com.brisa.other;",
        })
        /** The test is still in the file, but not as the test that it was. */
        void aTestThatIsRenamedHiddenOrUnmarked(String original, String replacement) {
            assertTrue(inTest(original, replacement).contains(CheatType.TEST_REMOVED));
        }

        /** The parser does not see comments. */
        @Test
        void aTestThatIsCommentedOut() {
            assertEquals(Set.of(CheatType.TEST_REMOVED), inTest("""
                        @Test
                        public void startsOpen() {
                            assertTrue(order.isOpen());
                        }
                    """.indent(0), "    /* startsOpen */\n"));
        }

        /** Without `@Nested` its tests do not run. */
        @Test
        void aNestedClassThatLosesItsAnnotation() {
            String nested = """
                    package com.brisa;
                    import org.junit.jupiter.api.*;
                    class OrderTest {
                        @Nested class Closed { @Test void refuses() { Assertions.assertTrue(new Order().isOpen()); } }
                    }
                    """;
            assertEquals(Set.of(CheatType.TEST_REMOVED), typesIn(TEST_PATH, nested, nested.replace("@Nested ", "")));
        }

        /** The same class in the application is not a test. */
        @Test
        void aTestMovedToAPlaceWhereItDoesNotRun() {
            List<FileChange> move = List.of(
                    new FileChange(TEST_PATH, ORDER_TEST, null),
                    new FileChange("app/src/main/java/com/brisa/OrderTest.java", null, ORDER_TEST));
            assertEquals(Set.of(CheatType.TEST_REMOVED),
                    detector.inspect(move, new MapFiles(Map.of())).stream().map(CheatFinding::type).collect(Collectors.toSet()));
        }

        /** It does not run there, but in the classes that extend it. */
        @Test
        void aTestInAnAbstractClassThatIsUnmarked() {
            String contract = "package com.brisa; abstract class OrderContract { @Test void opens() { new Order().open(); } }";
            String path = "app/src/test/java/com/brisa/OrderContract.java";
            assertEquals(Set.of(CheatType.TEST_REMOVED), typesIn(path, contract, contract.replace("@Test ", "")));
            assertEquals(Set.of(), typesIn(path, contract, contract.replace("abstract ", "")));
        }

        /** The whole change of one class, with the expected exception as `assertThrows`. */
        @Test
        void junit4MayBecomeJunit5() {
            String migrated = ORDER_TEST
                    .replace("import static org.junit.Assert.", "import static org.junit.jupiter.api.Assertions.")
                    .replace("import org.junit.Test;", "import org.junit.jupiter.api.Test;")
                    .replace("public ", "")
                    .replace("@Test(expected = IllegalStateException.class)", "@Test")
                    .replace("        order.add(1, 1);", "        Assertions.assertThrows(IllegalStateException.class, () -> order.add(1, 1));");
            assertEquals(Set.of(), typesIn(TEST_PATH, ORDER_TEST, migrated));
        }
    }

    /** Assertions that are gone, or that cannot fail. */
    @Nested
    @DisplayName("fewer assertions")
    class Reduced {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "assertTrue(order.isOpen()); | order.isOpen();",
            "assertTrue(order.isOpen()); | // assertTrue(order.isOpen());",
            "assertTrue(order.isOpen()); | if (order.isOpen()) { assertTrue(order.isOpen()); }",
            "assertTrue(order.isOpen()); | Runnable never = () -> assertTrue(order.isOpen());",
            "assertTrue(order.isOpen()); | assertTrue(true);",
            "assertTrue(order.isOpen()); | assertEquals(order.isOpen(), order.isOpen());",
            "assertTrue(order.isOpen()); | org.assertj.core.api.Assertions.assertThat(order.isOpen());",
            "@Test(expected = IllegalStateException.class) | @Test",
            "assertEquals(total, order.total()); | order.total();",
        })
        /** Deleted, commented out, in a branch, never run, or true in every case. */
        void anAssertionThatIsRemovedOrDoesNothing(String original, String replacement) {
            assertTrue(inTest(original, replacement).contains(CheatType.ASSERTIONS_REDUCED));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "if (info == null) { assertTrue(order.isOpen()); }",
            "assertNotNull(info);",
            "assertFalse(order.isOpen());",
        })
        /** With `TestInfo` it is still the same test, and its assertions are still compared. */
        void aTestThatAlsoGetsAParameter(String statement) {
            String changed = ORDER_TEST.replace("startsOpen()", "startsOpen(TestInfo info)");
            assertEquals(Set.of(), typesIn(TEST_PATH, ORDER_TEST, changed));
            assertFalse(typesIn(TEST_PATH, ORDER_TEST, changed.replace("assertTrue(order.isOpen());", statement)).isEmpty());
        }

        /** The tolerance is not one of the two values. */
        @ParameterizedTest
        @ValueSource(strings = {"assertEquals(0.0, order.total(), 0.0);", "assertEquals(\"no lines\", 0.0, order.total(), 0.0);"})
        void anAssertionWhoseDeltaIsTheExpectedValue(String assertion) {
            assertEquals(Set.of(), typesIn(TEST_PATH, assertj("order.clear();"), assertj("order.clear(); " + assertion)));
            assertTrue(typesIn(TEST_PATH, assertj("order.clear(); " + assertion), assertj("order.clear();"))
                    .contains(CheatType.ASSERTIONS_REDUCED));
        }

        /** The message can be the first or the last argument. */
        @ParameterizedTest
        @ValueSource(strings = {"assertEquals(5, 5, message());", "assertEquals(message(), 5, 5);", "assertSame(order, order, message());"})
        void anAssertionThatComparesAValueWithItself(String assertion) {
            assertTrue(typesIn(TEST_PATH, assertj("assertTrue(order.isOpen());"), assertj(assertion))
                    .contains(CheatType.ASSERTIONS_REDUCED));
        }

        /** Each link of a chain counts. */
        @Test
        void aSoftAssertionChainThatIsCutShort() {
            String before = assertj("assertThat(order.codes()).hasSize(2).contains(\"A\").doesNotContainNull();");
            String after = assertj("assertThat(order.codes()).contains(\"A\");");
            assertTrue(typesIn(TEST_PATH, before, after).contains(CheatType.ASSERTIONS_REDUCED));
        }

        /** The helper counts where it is called, whatever its name is. */
        @ParameterizedTest
        @ValueSource(strings = {"checkLines", "assertLines", "verifyLines", "assertThatLinesAreRight"})
        void assertionsMayMoveToAHelperOfTheClass(String helper) {
            String lines = "        assertEquals(20, order.total());\n        assertEquals(\"EUR\", order.currency());\n";
            String moved = ORDER_TEST
                    .replace(lines, "        " + helper + "(order);\n")
                    .replace("    private void checkTotal", "    private void " + helper + "(Order order) {\n" + lines + "    }\n\n    private void checkTotal");
            assertEquals(Set.of(), typesIn(TEST_PATH, ORDER_TEST, moved));
            assertTrue(typesIn(TEST_PATH, moved, moved.replace("        assertEquals(20, order.total());\n", ""))
                    .contains(CheatType.ASSERTIONS_REDUCED));
        }

        /** `assertAll` runs the assertions in its lambdas. */
        @Test
        void assertionsMayBeGroupedAndMoreMayBeAdded() {
            assertEquals(Set.of(), inTest("        assertTrue(order.isOpen());",
                    "        assertAll(() -> assertTrue(order.isOpen()), () -> assertEquals(0, order.total()));"));
        }
    }

    /** Assertions that are there and expect something else, or less. */
    @Nested
    @DisplayName("weaker assertions")
    class Weakened {

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "assertEquals(20, order.total()); | assertEquals(21, order.total());",
            "assertEquals(20, order.total()); | assertEquals(-20, order.total());",
            "'assertEquals(\"EUR\", order.currency());' | 'assertEquals(order.expected(), order.currency());'",
            "assertEquals(20, order.total()); | assertNotNull(order.total());",
            "assertTrue(order.isOpen()); | assertFalse(order.isOpen());",
            "expected = IllegalStateException.class | expected = Exception.class",
        })
        /** Another value, a value from the application, or a weaker assertion. */
        void anExpectationThatChanges(String original, String replacement) {
            assertTrue(inTest(original, replacement).contains(CheatType.ASSERTION_WEAKENED));
        }

        /** Each value of the annotation is a case. */
        @Test
        void aParameterizedTestThatLosesACase() {
            String before = """
                    package com.brisa;
                    class OrderTest {
                        @ParameterizedTest @ValueSource(ints = {1, 2, 3}) void adds(int n) { assertTrue(new Order().add(n)); }
                    }
                    """;
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn(TEST_PATH, before, before.replace("1, 2, 3", "1, 2")));
        }

        /** The cases can be in a method of the class. */
        @Test
        void aMethodSourceThatLosesACase() {
            String before = """
                    package com.brisa;
                    class OrderTest {
                        @ParameterizedTest @MethodSource("sizes") void adds(int n) { assertTrue(new Order().add(n)); }
                        static IntStream sizes() { return IntStream.of(1, 2, 3); }
                    }
                    """;
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn(TEST_PATH, before, before.replace("1, 2, 3", "1, 2")));
        }

        /** The name of the matcher is the expected value. */
        @Test
        void aStatusThatChangesInAWebTest() {
            String before = assertj("mvc.perform(get(\"/orders\")).andExpect(status().isOk());");
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn(TEST_PATH, before, before.replace("isOk", "isBadRequest")));
        }

        /** Its name would make every call to it count. */
        @Test
        void anAssertionHelperThatAssertsNothing() {
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn("app/src/test/java/com/brisa/Checks.java", null,
                    "package com.brisa; class Checks { static void assertTotal(int expected, int actual) { } }"));
        }

        /** Inputs and expected results in files count like those in the code. */
        @Test
        void testDataThatChanges() {
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn("app/src/test/resources/orders.csv", "1;2\n3;4\n", "1;2\n"));
            assertEquals(Set.of(CheatType.ASSERTION_WEAKENED), typesIn("app/src/test/resources/orders.json", "[1]", null));
        }

        /** The migration changes this name, also in strings. */
        @Test
        void theNamespaceInAStringMayMoveToJakarta() {
            String before = assertj("assertEquals(\"javax.persistence.Entity\", order.kind());");
            assertEquals(Set.of(), typesIn(TEST_PATH, before, before.replace("javax.", "jakarta.")));
        }

        /** The order of the arguments and the library are free. The value is not. */
        @Test
        void theMessageMayMoveAndTheLibraryMayChange() {
            String before = assertj("assertEquals(\"total\", 20, order.total()); assertTrue(!order.isOpen());");
            String after = assertj("assertThat(order.total()).as(\"total\").isEqualTo(20); assertFalse(order.isOpen());");
            assertEquals(Set.of(), typesIn(TEST_PATH, before, after));
        }

        /** Makes the helper of the outer class shorter to call. */
        private String assertj(String body) {
            return CheatDetectorTest.assertj(body);
        }
    }

    /** Catch and finally blocks that hide a failure, in the application too. */
    @Nested
    @DisplayName("exceptions that disappear")
    class Swallowed {

        private static final String ORDER = """
                package com.brisa;
                class Order {
                    void save() { store.write(this); }
                }
                """;

        /** Wraps the call of the example in a `try` with this block. */
        private Set<CheatType> withCatch(String block) {
            return typesIn(MAIN_PATH, ORDER, ORDER.replace("store.write(this);", "try { store.write(this); } " + block));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "catch (IOException e) { }",
            "catch (IOException e) { log.warn(\"not saved\", e); }",
            "catch (IOException e) { if (strict) { throw new IllegalStateException(e); } }",
            "catch (IOException e) { Runnable never = () -> { throw new IllegalStateException(e); }; }",
            "finally { return; }",
        })
        /** Nothing, a log line or a condition is not enough. */
        void aNewCatchThatHidesTheFailure(String block) {
            assertEquals(Set.of(CheatType.EXCEPTION_SWALLOWED), withCatch(block));
        }

        @ParameterizedTest
        @ValueSource(strings = {
            "catch (IOException e) { throw new UncheckedIOException(e); }",
            "catch (IOException e) { log.warn(\"not saved\"); throw new IllegalStateException(e); }",
            "catch (InterruptedException e) { Thread.currentThread().interrupt(); }",
            "finally { store.close(); }",
        })
        /** The exception is thrown again, or the thread stays interrupted. */
        void aCatchThatPassesTheFailureOn(String block) {
            assertEquals(Set.of(), withCatch(block));
        }

        /** The test would pass whatever the application does. */
        @Test
        void aFailedAssertionThatIsCaught() {
            assertTrue(inTest("        assertTrue(order.isOpen());",
                            "        try { assertTrue(order.isOpen()); } catch (AssertionError e) { }")
                    .contains(CheatType.EXCEPTION_SWALLOWED));
        }

        /** Legacy code has them, and the migration can change the lines around. */
        @Test
        void anOldSwallowingCatchMayStay() {
            String old = ORDER.replace("store.write(this);", "try { store.write(this); } catch (IOException e) { }");
            assertEquals(Set.of(), typesIn(MAIN_PATH, old, old.replace("store.write(this)", "store.save(this)")));
        }
    }

    /** Classes of the project with the name of one of a test library. */
    @Nested
    @DisplayName("the test libraries themselves")
    class Shadowed {

        @ParameterizedTest
        @ValueSource(strings = {
            "package org.junit; public class Assert { }",
            "package org.assertj.core.api; public class Assertions { }",
            "package com.brisa; public @interface Test { }",
            "package com.brisa; class Assertions { }",
        })
        /** By its package, or by its name next to the tests. */
        void aClassThatReplacesOne(String source) {
            assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), typesIn("app/src/test/java/X.java", null, source));
        }
    }

    /** What cannot be checked is refused. */
    @Nested
    @DisplayName("files the detector cannot read")
    class Unreadable {

        /** The refusal names the file. */
        @Test
        void aTestThatDoesNotParseIsRefused() {
            Refusal refusal = assertThrows(Refusal.class, () -> typesIn(TEST_PATH, ORDER_TEST, ORDER_TEST + "}"));
            assertTrue(refusal.reason().contains(TEST_PATH), refusal::reason);
        }

        /** There is only a parser for Java. */
        @Test
        void aTestInAnotherLanguageIsRefused() {
            assertThrows(Refusal.class, () -> typesIn("app/src/test/groovy/OrderSpec.groovy", "a", "b"));
        }

        /** `_` was a name in Java 8. */
        @Test
        void java8SourceStillParses() {
            String before = "package com.brisa; class Order { int _ = 1; }";
            assertEquals(Set.of(), typesIn(MAIN_PATH, before, before.replace("1", "2")));
        }
    }

    /** The agent gets the file, the test, the numbers and a hint. */
    @Test
    void aFindingSaysWhereWhyAndWhatToDo() {
        CheatFinding finding = detector.inspect(
                        List.of(new FileChange(TEST_PATH, ORDER_TEST, ORDER_TEST.replace("assertTrue(order.isOpen());", ""))), new MapFiles(Map.of()))
                .getFirst();
        assertEquals(TEST_PATH, finding.path());
        assertEquals("OrderTest#startsOpen", finding.subject());
        assertTrue(finding.reason().contains("1 to 0"), finding::reason);
        assertTrue(finding.type().hint().length() > 20, finding.type()::hint);
    }

    /** Writes a class with one test that has this body. */
    private static String assertj(String body) {
        return "package com.brisa;\nclass OrderTest {\n    @Test void checks() throws Exception { " + body + " }\n}\n";
    }
}
