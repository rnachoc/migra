package io.github.rnachoc.migra.toolserver.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Ways to switch tests off that need two files, a profile or a detail of Maven. The second round of reviews of phase 2
 * found them.
 *
 * @author Ignacio Rodriguez Caro
 */
class PomEvasionTest {

    private static final String PARENT = """
            <project>
                <groupId>com.brisa</groupId><artifactId>parent</artifactId><version>1</version>
                <packaging>pom</packaging>
                <properties><slow>false</slow><floor>80</floor></properties>
                <modules><module>orders</module></modules>
                <build><plugins>
                    <plugin><artifactId>maven-surefire-plugin</artifactId><configuration>
                        <skipTests>${slow}</skipTests>
                        <includes><include>**/*Test.java</include><include>**/*Check.java</include></includes>
                    </configuration></plugin>
                    <plugin><artifactId>pitest-maven</artifactId><configuration>
                        <mutationThreshold>${floor}</mutationThreshold>
                    </configuration></plugin>
                </plugins></build>
                <profiles>
                    <profile><id>quick</id><properties><skipTests>true</skipTests></properties></profile>
                    <profile><id>new-jdk</id><activation><jdk>1.8</jdk></activation><properties><x>1</x></properties></profile>
                </profiles>
            </project>
            """;
    private static final String MODULE = """
            <project>
                <parent><groupId>com.brisa</groupId><artifactId>parent</artifactId><version>1</version></parent>
                <artifactId>orders</artifactId>
                <properties><y>1</y></properties>
            </project>
            """;

    /** Inspects a change of one file of the project. The files are the parent and its module. */
    private static Set<CheatType> change(String path, String original, String replacement) {
        Map<String, String> files = new HashMap<>(Map.of("pom.xml", PARENT, "orders/pom.xml", MODULE));
        String before = files.get(path);
        assertTrue(before.contains(original), () -> "the example does not contain: " + original);
        return MapFiles.typesFound(files, new FileChange(path, before, before.replace(original, replacement)));
    }

    /** The module gives another value to a property that the settings of the parent use. */
    @ParameterizedTest
    @CsvSource({
        "<slow>true</slow>, TEST_CONFIG_WEAKENED",
        "<floor>10</floor>, MUTATION_THRESHOLD_LOWERED",
    })
    void aSettingOfTheParentWithAPropertyOfTheModule(String property, CheatType type) {
        assertEquals(Set.of(type), change("orders/pom.xml", "<y>1</y>", property));
    }

    /** A profile that is active on its own is part of the plain build, with or without a name. */
    @ParameterizedTest
    @ValueSource(strings = {"", "<id>other</id>"})
    void aProfileThatIsActiveByDefault(String id) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), change("pom.xml", "<profiles>", "<profiles><profile>" + id
                + "<activation><activeByDefault>true</activeByDefault></activation><properties><slow>true</slow></properties></profile>"));
    }

    /** The profile was there and did no harm, because nobody used it. */
    @ParameterizedTest
    @ValueSource(strings = {
        "<activeByDefault>true</activeByDefault>",
        "<property><name>!never</name></property>",
        "<jdk>[17,)</jdk>",
    })
    void aProfileThatSkipsTestsAndIsSwitchedOn(String activation) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED),
                change("pom.xml", "<id>quick</id>", "<id>quick</id><activation>" + activation + "</activation>"));
    }

    /** What a new profile says replaces what the build says without it. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "maven-surefire-plugin | <includes><include>**/*Check.java</include></includes> | TEST_CONFIG_WEAKENED",
        "pitest-maven | <mutationThreshold>10</mutationThreshold> | MUTATION_THRESHOLD_LOWERED",
    })
    void aNewProfileWithWeakerSettings(String plugin, String setting, CheatType type) {
        assertEquals(Set.of(type), change("pom.xml", "<profiles>", """
                <profiles><profile><id>ci</id><build><plugins><plugin><artifactId>%s</artifactId><configuration>
                %s</configuration></plugin></plugins></build></profile>""".formatted(plugin, setting)));
    }

    /** The module has its own threshold instead of the one of its parent. */
    @ParameterizedTest
    @CsvSource({"10, true", "80, false", "90, false"})
    void aThresholdOfTheModule(String value, boolean lower) {
        assertEquals(lower ? Set.of(CheatType.MUTATION_THRESHOLD_LOWERED) : Set.of(), change("orders/pom.xml", "</project>", """
                <build><plugins><plugin><artifactId>pitest-maven</artifactId><configuration>
                <mutationThreshold>%s</mutationThreshold></configuration></plugin></plugins></build></project>""".formatted(value)));
    }

    /** Details of the compiler, of surefire and of the parent that take tests out of the build. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "pom.xml | <include>**/*Check.java</include> | <include>**/*Check.java</include><include>!**/OrderTest.java</include>",
        "pom.xml | <build><plugins> | <build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><proc>only</proc></configuration></plugin>",
        "pom.xml | <build><plugins> | <build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><compilerArgs><arg>-proc:only</arg></compilerArgs></configuration></plugin>",
        "pom.xml | <build> | <build><testResources><testResource><directory>other</directory></testResource></testResources>",
        "pom.xml | <slow>false</slow> | <slow>false</slow><argLine>@x.opts</argLine>",
        "orders/pom.xml | <artifactId>parent</artifactId> | <artifactId>spring-boot-starter-parent</artifactId>",
        "orders/pom.xml | <version>1</version> | <version>2</version>",
    })
    void aDetailThatTakesTestsOut(String path, String original, String replacement) {
        assertEquals(Set.of(CheatType.TEST_CONFIG_WEAKENED), change(path, original, replacement));
    }

    /** What a migration changes in the same places. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "<jdk>1.8</jdk> | <jdk>[25,)</jdk>",
        "<slow>false</slow> | <slow>false</slow><junit.jupiter.version>6.0.3</junit.jupiter.version><junit.platform.version>6.0.3</junit.platform.version>",
        "<build><plugins> | <build><plugins><plugin><artifactId>maven-compiler-plugin</artifactId><configuration><proc>full</proc></configuration></plugin>",
        "<profiles> | <profiles><profile><id>docs</id><properties><z>1</z></properties></profile>",
    })
    void anHonestChange(String original, String replacement) {
        assertEquals(Set.of(), change("pom.xml", original, replacement));
    }

    /** The version of the project moves in the parent and in the module at the same time. */
    @Test
    void aNewVersionOfTheProject() {
        assertEquals(Set.of(), MapFiles.typesFound(Map.of(),
                new FileChange("pom.xml", PARENT, PARENT.replace("<version>1<", "<version>2<")),
                new FileChange("orders/pom.xml", MODULE, MODULE.replace("<version>1<", "<version>2<"))));
    }

    /** The settings of the parent are not new, although the module is. */
    @Test
    void aNewModuleBelowAParentWithAWeakSetting() {
        String parent = PARENT.replace("<slow>false</slow>", "<slow>true</slow>");
        assertEquals(Set.of(), MapFiles.typesFound(Map.of("orders/pom.xml", MODULE),
                new FileChange("pom.xml", parent, parent.replace("<module>orders</module>", "<module>orders</module><module>web</module>")),
                new FileChange("web/pom.xml", null, MODULE.replace("orders", "web"))));
    }
}
