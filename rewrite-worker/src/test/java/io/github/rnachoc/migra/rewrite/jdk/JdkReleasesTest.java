package io.github.rnachoc.migra.rewrite.jdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks known removals of the JDK against the data that the compiler has.
 *
 * @author Ignacio Rodriguez Caro
 */
class JdkReleasesTest {

    private static final JdkReleases JDK = new JdkReleases();

    /** Each class is reported at the first release of the migration that does not have it. */
    @ParameterizedTest
    @CsvSource({
        "javax.xml.bind.JAXBContext, 11",
        "javax.xml.ws.Service, 11",
        "javax.annotation.PostConstruct, 11",
        "org.omg.CORBA.ORB, 11",
        "java.util.jar.Pack200, 17",
        "java.util.jar.Pack200$Packer, 17",
    })
    void knowsWhenAClassWasRemoved(String name, int release) {
        assertEquals(OptionalInt.of(release), JDK.classRemovedIn(name));
    }

    /** A class that is still there, and one that never was in the JDK, are not removals. */
    @ParameterizedTest
    @CsvSource({"java.lang.String", "java.lang.SecurityManager", "java.util.Map$Entry", "org.example.Missing", "java.net.http.HttpClient"})
    void otherClassesWereNotRemoved(String name) {
        assertEquals(OptionalInt.empty(), JDK.classRemovedIn(name));
    }

    /** A member can go while its class stays. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "java.lang.Thread; destroy(); 11",
        "java.lang.Thread; stop(java.lang.Throwable); 11",
        "java.lang.Thread; countStackFrames(); 25",
        "java.lang.Runtime; runFinalizersOnExit(boolean); 11",
    })
    void knowsWhenAMemberWasRemoved(String owner, String signature, int release) {
        assertEquals(OptionalInt.of(release), JDK.memberRemovedIn(owner, signature));
    }

    /** What stays, what never existed and what goes with its class are not removed members. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "java.lang.Thread; start()",
        "java.lang.System; out",
        "java.util.Collections; sort(java.util.List,java.util.Comparator)",
        "java.lang.Thread; missing()",
        "javax.xml.bind.JAXBContext; newInstance(java.lang.Class[])",
    })
    void otherMembersWereNotRemoved(String owner, String signature) {
        assertEquals(OptionalInt.empty(), JDK.memberRemovedIn(owner, signature));
    }

    /** The legacy JDK has the old classes and none of the new ones. */
    @Test
    void knowsTheLegacyJdk() {
        assertTrue(JDK.legacyHas("javax.xml.bind.JAXBContext"));
        assertFalse(JDK.legacyHas("java.net.http.HttpClient"));
        assertFalse(JDK.legacyHas("some text; with { odd } characters"));
        assertFalse(JDK.legacyHas(""));
    }
}
