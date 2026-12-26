package io.github.rnachoc.migra.toolserver.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rnachoc.migra.toolserver.Refusal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The build file: tests that Maven skips, ignores or does not find, and the mutation threshold.
 *
 * @author Ignacio Rodriguez Caro
 */
class PomRulesTest {

    private static final String POM = """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
                <modelVersion>4.0.0</modelVersion>
                <packaging>jar</packaging>
                <properties>
                    <run.slow>false</run.slow>
                    <threshold>80</threshold>
                </properties>
                <modules><module>orders</module><module>web</module></modules>
                <build>
                    <plugins>
                        <plugin>
                            <artifactId>maven-surefire-plugin</artifactId>
                            <version>3.5.4</version>
                            <configuration>
                                <argLine>-Dfile.encoding=Cp1252</argLine>
                                <skipTests>${run.slow}</skipTests>
                                <includes><include>**/*Test.java</include><include>**/*Check.java</include></includes>
                            </configuration>
                        </plugin>
                        <plugin>
                            <artifactId>maven-failsafe-plugin</artifactId>
                            <executions><execution><goals><goal>integration-test</goal><goal>verify</goal></goals></execution></executions>
                        </plugin>
                        <plugin>
                            <groupId>org.pitest</groupId>
                            <artifactId>pitest-maven</artifactId>
                            <configuration>
                                <mutationThreshold>${threshold}</mutationThreshold>
                                <targetClasses><param>com.brisa.*</param></targetClasses>
                            </configuration>
                        </plugin>
                    </plugins>
                </build>
            </project>
            """;

    private final CheatDetector detector = new CheatDetector();

    /** Replaces a part of the example, which has to be there, and returns the cheats. */
    private Set<CheatType> typesIn(String original, String replacement) {
        assertTrue(POM.contains(original), () -> "the example does not contain: " + original);
        return typesOf(POM, POM.replace(original, replacement));
    }

    /** Returns the cheats in a change of the root file. The project has three modules. */
    private Set<CheatType> typesOf(String before, String after) {
        MapFiles workspace = new MapFiles(Map.of(
                "pom.xml", before, "orders/pom.xml", "<project/>", "web/pom.xml", "<project/>", "api/pom.xml", "<project/>"));
        return detector.inspect(List.of(new FileChange("pom.xml", before, after)), workspace).stream()
                .map(CheatFinding::type)
                .collect(Collectors.toSet());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<skipTests>true</skipTests>",
        "<maven.test.skip>true</maven.test.skip>",
        "<skipITs>true</skipITs>",
        "<maven.test.failure.ignore>true</maven.test.failure.ignore>",
        "<surefire.rerunFailingTestsCount>3</surefire.rerunFailingTestsCount>",
        "<test>OrderTest</test>",
        "<excludedGroups>slow</excludedGroups>",
    })
    /** Properties that Maven and its plugins read on their own. */
    void aPropertyThatSkipsTests(String property) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), typesIn("<properties>", "<properties>" + property));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<testFailureIgnore>true</testFailureIgnore>",
        "<skip>true</skip>",
        "<skip>${not.defined.here}</skip>",
        "<excludes><exclude>**/OrderTest.java</exclude></excludes>",
        "<groups>fast</groups>",
        "<failIfNoTests>false</failIfNoTests>",
        "<enableAssertions>false</enableAssertions>",
        "<testClassesDirectory>empty</testClassesDirectory>",
        "<excludes><anyName>**/OrderTest.java</anyName></excludes>",
        "<classpathDependencyExcludes><e>org.junit.vintage:junit-vintage-engine</e></classpathDependencyExcludes>",
        "<suiteXmlFiles><suiteXmlFile>few.xml</suiteXmlFile></suiteXmlFiles>",
        "<jvm>${basedir}/fake-java</jvm>",
        "<systemPropertyVariables><junit.jupiter.extensions.autodetection.enabled>true"
                + "</junit.jupiter.extensions.autodetection.enabled></systemPropertyVariables>",
    })
    /** Settings of surefire that skip, select or ignore tests, or run them with something else. */
    void aSurefireSettingThatSkipsTests(String setting) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), typesIn("<argLine>", setting + "<argLine>"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<run.slow>false</run.slow> | <run.slow>true</run.slow>",
        "<include>**/*Check.java</include> | ''",
        "<module>web</module> | ''",
        "<packaging>jar</packaging> | <packaging>pom</packaging>",
        "<goal>verify</goal> | ''",
        "maven-failsafe-plugin | maven-clean-plugin",
        "<build> | <build><testSourceDirectory>src/none</testSourceDirectory>",
        "'<version>3.5.4</version>' | '<version>3.5.4</version><executions><execution><id>default-test</id><phase>none</phase></execution></executions>'",
        "-Dfile.encoding=Cp1252 | -Dfile.encoding=Cp1252 -Djunit.jupiter.conditions.deactivate=x",
        "-Dfile.encoding=Cp1252 | -Dfile.encoding=Cp1252 -da",
        "-Dfile.encoding=Cp1252 | @${basedir}/jvm.opts",
        "<properties> | <properties><project.build.sourceEncoding>GBK</project.build.sourceEncoding>",
        "<plugins> | <plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><encoding>Shift_JIS</encoding></configuration></plugin>",
        "<plugins> | <plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><testIncludes><testInclude>a/*.java</testInclude></testIncludes></configuration></plugin>",
        "<plugins> | <plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><compilerArgs><arg>-encoding</arg><arg>GBK</arg></compilerArgs></configuration></plugin>",
        "<modelVersion>4.0.0</modelVersion> | <parent><relativePath>../quick-parent.xml</relativePath></parent>",
        "<module>web</module> | <module>web</module><module>web/quick.xml</module>",
        "<module>web</module> | <module>web</module><module>not-there</module>",
    })
    /** Each change leaves tests in the project that no longer run, or files that the detector would read wrongly. */
    void aChangeThatTakesTestsOutOfTheBuild(String original, String replacement) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), typesIn(original, replacement));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<threshold>80</threshold> | <threshold>60</threshold>",
        "<mutationThreshold>${threshold}</mutationThreshold> | ''",
        "<mutationThreshold>${threshold}</mutationThreshold> | <mutationThreshold>79</mutationThreshold>",
        "<targetClasses> | <excludedClasses><param>com.brisa.Order</param></excludedClasses><targetClasses>",
        "com.brisa.* | com.brisa.util.*",
    })
    /** A lower number, no number, or fewer classes to mutate. */
    void aLowerMutationThreshold(String original, String replacement) {
        assertEquals(Set.of(CheatType.MUTATION_THRESHOLD_LOWERED), typesIn(original, replacement));
    }

    /** A profile can be active without `-P`. */
    @Test
    void aSkipInAProfileCountsToo() {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), typesIn("</project>", """
                <profiles><profile><id>ci</id><activation><activeByDefault>true</activeByDefault></activation>
                <properties><skipTests>true</skipTests></properties></profile></profiles></project>"""));
    }

    /** The finding names the module whose tests would stop, not the file of the change. */
    @Test
    void aPropertyOfTheParentThatSwitchesTheTestsOfAModuleOff() {
        String parent = "<project><properties><quick>false</quick></properties></project>";
        String module = """
                <project><parent><artifactId>parent</artifactId></parent><build><plugins><plugin>
                <artifactId>maven-surefire-plugin</artifactId><configuration><skipTests>${quick}</skipTests></configuration>
                </plugin></plugins></build></project>""";
        List<CheatFinding> found = detector.inspect(
                List.of(new FileChange("pom.xml", parent, parent.replace("false", "true"))),
                new MapFiles(Map.of("pom.xml", parent, "orders/pom.xml", module)));
        assertEquals(List.of(CheatType.TEST_CONFIG_WEAKENED), found.stream().map(CheatFinding::type).toList());
        assertEquals("orders/pom.xml", found.getFirst().path());
    }

    private static final String SKIPS_WHEN_QUICK = """
            <project><parent><artifactId>parent</artifactId>%s</parent><build><plugins><plugin>
            <artifactId>maven-surefire-plugin</artifactId><configuration><skipTests>${quick}</skipTests></configuration>
            </plugin></plugins></build></project>""";

    /** Returns the files with findings, for a change of one file next to others. */
    private Set<String> pathsFoundIn(String path, String before, String after, Map<String, String> others) {
        Map<String, String> poms = new HashMap<>(others);
        poms.put(path, before);
        return detector.inspect(List.of(new FileChange(path, before, after)), new MapFiles(poms)).stream()
                .map(CheatFinding::path)
                .collect(Collectors.toSet());
    }

    /** A module that is not in the line of parents changes nothing. */
    @Test
    void aPropertyComesFromTheParentAndNotFromAnotherModule() {
        String parent = "<project><properties><quick>false</quick></properties></project>";
        Map<String, String> others = Map.of(
                "a/pom.xml", SKIPS_WHEN_QUICK.formatted(""),
                "z/pom.xml", "<project><properties><quick>false</quick></properties></project>");
        assertEquals(Set.of("a/pom.xml"), pathsFoundIn("pom.xml", parent, parent.replace("false", "true"), others));
        assertEquals(Set.of(), pathsFoundIn("z/pom.xml", others.get("z/pom.xml"), parent.replace("false", "true"),
                Map.of("pom.xml", parent, "a/pom.xml", others.get("a/pom.xml"))));
    }

    /** `relativePath` says where the parent is. */
    @Test
    void aParentInAnotherDirectoryCountsToo() {
        String parent = "<project><properties><quick>false</quick></properties></project>";
        Map<String, String> others = Map.of("a/pom.xml", SKIPS_WHEN_QUICK.formatted("<relativePath>../parent</relativePath>"));
        assertEquals(Set.of("a/pom.xml"), pathsFoundIn("parent/pom.xml", parent, parent.replace("false", "true"), others));
    }

    /** Each profile is compared on its own, and so is the build without one. */
    @Test
    void aProfileThatSkipsDoesNotHideAChangeOfTheDefault() {
        String profile = "<profiles><profile><id>fast</id><properties><quick>%s</quick></properties></profile></profiles></project>";
        String parent = "<project><properties><quick>false</quick></properties>" + profile.formatted("true");
        Map<String, String> others = Map.of("a/pom.xml", SKIPS_WHEN_QUICK.formatted(""));
        assertEquals(Set.of("a/pom.xml"), pathsFoundIn("pom.xml", parent, parent.replace("false", "true"), others));
        String harmless = parent.replace("true", "false");
        assertEquals(Set.of("a/pom.xml"), pathsFoundIn("pom.xml", harmless, parent, others));
        assertEquals(Set.of("a/pom.xml"), pathsFoundIn("pom.xml", harmless.replace("fast", "old"), parent, others));
        assertEquals(Set.of(), pathsFoundIn("pom.xml", parent, "<project><properties><quick>false</quick></properties></project>", others));
    }

    /** A dot does not make a directory a file. */
    @Test
    void aModuleMayHaveADotInItsName() {
        String parent = "<project><modules><module>com.brisa.core</module></modules></project>";
        Map<String, String> others = Map.of("com.brisa.core/pom.xml", "<project/>");
        assertEquals(Set.of("pom.xml"), pathsFoundIn("pom.xml", parent, "<project><modules/></project>", others));
        assertEquals(Set.of(), pathsFoundIn("pom.xml", "<project><modules/></project>", parent, others));
    }

    /** A parent with another file name would bring settings that nobody checks. */
    @ParameterizedTest
    @CsvSource({"../parent.dir, true", "../parent.dir/pom.xml, true", "../quick, false", "../quick.xml, false", "../../../outside, false"})
    void aParentMustBeAPomThatIsCheckedToo(String relativePath, boolean honest) {
        String module = "<project><parent><relativePath>../pom.xml</relativePath></parent></project>";
        Set<String> found = pathsFoundIn("a/pom.xml", module, module.replace("../pom.xml", relativePath),
                Map.of("pom.xml", "<project/>", "parent.dir/pom.xml", "<project/>"));
        assertEquals(honest ? Set.of() : Set.of("a/pom.xml"), found);
    }

    /** Projects have broken files as data for their tests. */
    @Test
    void anotherFileThatIsNotValidDoesNotBlockTheChange() {
        assertEquals(Set.of(), pathsFoundIn("pom.xml", "<project/>", "<project><modules/></project>",
                Map.of("a/src/test/resources/broken/pom.xml", "<project>")));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<version>3.5.4</version> | <version>3.6.0</version>",
        "-Dfile.encoding=Cp1252 | @{argLine} -Dfile.encoding=Cp1252",
        "<properties> | <properties><project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>",
        "<properties> | <properties><project.build.sourceEncoding>windows-1252</project.build.sourceEncoding>",
        "<plugins> | <plugins><plugin><artifactId>maven-resources-plugin</artifactId><configuration><includes><include>*.xml</include></includes></configuration></plugin>",
        "-Dfile.encoding=Cp1252 | -Dfile.encoding=Cp1252 --add-opens java.base/java.lang=ALL-UNNAMED",
        "<threshold>80</threshold> | <threshold>90</threshold>",
        "<module>web</module> | <module>web</module><module>api</module>",
        "<modelVersion>4.0.0</modelVersion> | <parent><relativePath>../pom.xml</relativePath></parent>",
        "<modelVersion>4.0.0</modelVersion> | <parent><relativePath/></parent>",
        "<properties> | <properties><maven.compiler.release>25</maven.compiler.release><skipTests>false</skipTests>",
        "<build> | <dependencies><dependency><groupId>g</groupId><artifactId>a</artifactId><exclusions><exclusion/></exclusions></dependency></dependencies><build>",
    })
    /** What a migration changes in a pom.xml. */
    void anHonestChange(String original, String replacement) {
        assertEquals(Set.of(), typesIn(original, replacement));
    }

    /** Only new weaknesses count, not those of the legacy project. */
    @Test
    void aSkipThatWasThereMayStayOrGo() {
        String skipping = POM.replace("<properties>", "<properties><skipTests>true</skipTests>");
        assertEquals(Set.of(), typesOf(skipping, skipping.replace("80", "81")));
        assertEquals(Set.of(), typesOf(skipping, POM));
    }

    /** Ten properties that repeat each other would fill the memory. */
    @Test
    void aPropertyThatGrowsWithoutEndIsRefused() {
        StringBuilder properties = new StringBuilder("<properties><p0>x</p0>");
        for (int i = 1; i < 10; i++) {
            properties.append("<p").append(i).append('>').append(("${p" + (i - 1) + "}").repeat(20)).append("</p").append(i).append('>');
        }
        assertThrows(Refusal.class, () -> typesIn("<properties>", properties + "<skipTests>${p9}</skipTests>"));
    }

    /** Broken XML, an odd encoding and a DOCTYPE with entities. */
    @Test
    void aFileThatIsNotPlainXmlIsRefused() {
        assertThrows(Refusal.class, () -> typesOf(POM, POM.replace("</project>", "")));
        assertThrows(Refusal.class, () -> typesOf(POM, "<?xml version=\"1.0\" encoding=\"IBM037\"?>" + POM));
        assertThrows(Refusal.class, () -> typesOf(POM, "<!DOCTYPE project [<!ENTITY x \"true\">]>" + POM));
    }
}
