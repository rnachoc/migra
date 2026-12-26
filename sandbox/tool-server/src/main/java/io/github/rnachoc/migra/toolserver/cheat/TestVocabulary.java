package io.github.rnachoc.migra.toolserver.cheat;

import java.util.Set;

/**
 * The names that JUnit 3, 4 and 5, TestNG, AssertJ, Hamcrest, Mockito and Spring Test give to things.
 *
 * @author Ignacio Rodriguez Caro
 */
final class TestVocabulary {

    static final Set<String> TEST_ANNOTATIONS =
            Set.of("Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate", "Theory");

    /** Types that can skip a test, or catch what it throws, when a test uses or registers them. */
    static final Set<String> INTERCEPTORS = Set.of(
            "ExecutionCondition", "InvocationInterceptor", "TestExecutionExceptionHandler",
            "LifecycleMethodExecutionExceptionHandler", "TestInstantiationAwareExtension", "PostDiscoveryFilter",
            "Extension", "BeforeAllCallback", "BeforeEachCallback", "BeforeTestExecutionCallback", "AfterTestExecutionCallback",
            "AfterEachCallback", "AfterAllCallback", "TestInstanceFactory", "TestInstancePostProcessor",
            "TestInstancePreConstructCallback", "TestInstancePreDestroyCallback", "TestTemplateInvocationContextProvider",
            "TestRule", "MethodRule", "TestWatcher", "Runner", "ParentRunner", "BlockJUnit4ClassRunner",
            "JUnit4", "SpringRunner", "SpringJUnit4ClassRunner", "IAnnotationTransformer", "IHookable", "IMethodInterceptor",
            "IInvokedMethodListener");

    static final Set<String> SKIP_EXCEPTIONS =
            Set.of("TestAbortedException", "AssumptionViolatedException", "SkipException", "TestSkippedException");

    static final Set<String> BROAD_EXCEPTIONS =
            Set.of("Throwable", "Exception", "RuntimeException", "Error", "AssertionError", "Object",
                    // What a failed assertion throws.
                    "AssertionFailedError", "MultipleFailuresError", "ComparisonFailure", "ArrayComparisonFailure",
                    "AssertionFailure", "MockitoAssertionError");

    /** A test library class with one of these names, declared in the project, would win over the real one. */
    static final Set<String> LIBRARY_TYPES = Set.of(
            "Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate", "Before", "After", "BeforeEach",
            "AfterEach", "BeforeClass", "AfterClass", "BeforeAll", "AfterAll", "Nested", "RunWith", "ExtendWith", "Assert", "Assertions",
            "SoftAssertions", "Assume", "Assumptions", "MatcherAssert", "Mockito", "MockMvc", "MockMvcResultMatchers");

    /** A method with one of these names wins over the imported one in its class and in the classes that extend it. */
    private static final Set<String> LIBRARY_ASSERTIONS = Set.of(
            "assertEquals", "assertNotEquals", "assertTrue", "assertFalse", "assertNull", "assertNotNull", "assertSame",
            "assertNotSame", "assertArrayEquals", "assertIterableEquals", "assertLinesMatch", "assertThrows",
            "assertThrowsExactly", "assertDoesNotThrow", "assertTimeout", "assertTimeoutPreemptively", "assertInstanceOf",
            "assertAll", "assertThat", "assertThatThrownBy", "assertThatCode", "assertThatExceptionOfType",
            "assertThatNoException", "assertThatObject", "assertSoftly", "assertWith");
    /** Too common in applications to refuse them there. */
    private static final Set<String> SHORT_LIBRARY_ASSERTIONS = Set.of(
            "fail", "failBecauseExceptionWasNotThrown", "verify", "verifyNoInteractions", "verifyNoMoreInteractions",
            "andExpect", "andExpectAll");

    static final Set<String> LIBRARY_PACKAGES = Set.of(
            "org.junit", "junit", "org.testng", "org.assertj", "org.hamcrest", "org.mockito", "org.opentest4j",
            "org.springframework.test", "org.apache.maven");

    private static final Set<String> WEAK = Set.of(
            "assertNotNull", "assertNotSame", "assertNotEquals", "assertInstanceOf", "assertDoesNotThrow", "assertTimeout",
            "assertTimeoutPreemptively", "isNotNull", "isNotSameAs", "isNotEqualTo", "isInstanceOf", "doesNotThrowAnyException");

    private static final Set<String> OF_EVERY_OBJECT =
            Set.of("hashCode", "equals", "toString", "getClass", "notify", "notifyAll", "wait");

    /** Links of an AssertJ chain that choose or describe the value and check nothing. */
    private static final Set<String> NEUTRAL = Set.of(
            "as", "describedAs", "withFailMessage", "overridingErrorMessage", "extracting", "flatExtracting", "first", "last",
            "element", "singleElement", "filteredOn", "asString", "asList", "asInstanceOf", "size", "returnToIterable", "and",
            "usingRecursiveComparison", "withStrictTypeChecking", "inHexadecimal", "inBinary");

    private static final Set<String> TRANSPARENT_FOR_LAMBDAS =
            Set.of("assertAll", "assertSoftly", "assertTimeout", "assertTimeoutPreemptively", "assertDoesNotThrow");

    /** The assumptions of JUnit. Applications have other methods that start with `assume`, such as `assumeRole`. */
    private static final Set<String> LIBRARY_ASSUMPTIONS =
            Set.of("assumeTrue", "assumeFalse", "assumingThat", "assumeThat", "assumeNotNull", "assumeNoException");

    private static final Set<String> NEED_A_FAILURE =
            Set.of("assertThrows", "assertThrowsExactly", "assertThatThrownBy", "isThrownBy", "expectThrows");

    /** Not used: this class only has static methods. */
    private TestVocabulary() {}

    /** Says whether a declared method would take the place of an assertion of a library. */
    static boolean isLibraryAssertion(String method, boolean inTests) {
        return LIBRARY_ASSERTIONS.contains(method) || inTests && SHORT_LIBRARY_ASSERTIONS.contains(method);
    }

    /** Says whether an annotation with this name can switch a test off, or let the build leave it out. */
    static boolean canDisable(String annotation) {
        return annotation.startsWith("Disabled")
                || annotation.startsWith("Enabled")
                || annotation.startsWith("Ignore")
                || annotation.equals("IfProfileValue")
                || annotation.equals("Tag")
                || annotation.equals("Category");
    }

    /** Says whether a method with this name checks something. */
    static boolean isAssertion(String method) {
        return method.startsWith("assert")
                || method.startsWith("verify")
                || method.startsWith("expect") && !method.startsWith("expected")
                || method.startsWith("andExpect")
                || method.equals("fail")
                || method.equals("failBecauseExceptionWasNotThrown")
                || method.equals("isThrownBy");
    }

    /** `assertThat(actual)` checks nothing by itself: the calls after it do. */
    static boolean startsChain(String method, int arguments) {
        return method.startsWith("assertThat")
                && !method.equals("assertThatThrownBy")
                && (arguments == 1 || method.startsWith("assertThatExceptionOfType"));
    }

    /** Says whether an assertion only runs others, so that it checks nothing itself. */
    static boolean onlyGroups(String method) {
        return method.equals("assertAll") || method.equals("assertSoftly");
    }

    /** Says whether a call can end a test without a failure. In an application, only the names of the libraries count. */
    static boolean isAssumption(String method, boolean inTests) {
        return inTests ? method.startsWith("assum") : LIBRARY_ASSUMPTIONS.contains(method);
    }

    /** Says whether a link of a chain checks nothing. */
    static boolean isNeutral(String link) {
        return NEUTRAL.contains(link) || loosens(link);
    }

    /** Says whether a link of a chain changes when two values are equal. */
    static boolean loosens(String link) {
        return link.startsWith("using") || link.startsWith("ignoring") || link.startsWith("withComparator")
                || link.startsWith("withEqualsFor") || link.startsWith("comparingOnly");
    }

    /** Says whether Mockito ignores a call after `verify(mock)`: every object has these methods. */
    static boolean isNeverVerified(String method) {
        return OF_EVERY_OBJECT.contains(method);
    }

    /** Says whether an assertion does not compare a value. */
    static boolean isWeak(String method) {
        return WEAK.contains(method);
    }

    /** Says whether a call runs its lambdas exactly once, so that assertions in them count. */
    static boolean runsItsLambdas(String method) {
        return TRANSPARENT_FOR_LAMBDAS.contains(method);
    }

    /** The code in the lambda has to throw, or the test fails. */
    static boolean needsAFailure(String method) {
        return NEED_A_FAILURE.contains(method);
    }

    /** Says whether a package or a full name belongs to a test library. */
    static boolean isLibraryPackage(String name) {
        return LIBRARY_PACKAGES.stream().anyMatch(library -> name.equals(library) || name.startsWith(library + "."));
    }
}
