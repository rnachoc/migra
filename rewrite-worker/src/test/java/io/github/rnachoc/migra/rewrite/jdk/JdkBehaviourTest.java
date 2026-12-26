package io.github.rnachoc.migra.rewrite.jdk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rnachoc.migra.rewrite.bytecode.CodeUse;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Checks which calls count as a change of behavior.
 *
 * @author Ignacio Rodriguez Caro
 */
class JdkBehaviourTest {

    /** Calls that depend on a default of the JDK are found, and the same calls with an explicit value are not. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            java.lang.String;                 getBytes();                                               DEFAULT_CHARSET
            java.lang.String;                 getBytes(java.lang.String);
            java.lang.String;                 <init>(byte[]);                                           DEFAULT_CHARSET
            java.lang.String;                 <init>(byte[],java.nio.charset.Charset);
            java.io.InputStreamReader;        <init>(java.io.InputStream);                              DEFAULT_CHARSET
            java.io.InputStreamReader;        <init>(java.io.InputStream,java.nio.charset.Charset);
            java.nio.charset.Charset;         defaultCharset();                                         DEFAULT_CHARSET
            java.text.NumberFormat;           getCurrencyInstance(java.util.Locale);                    LOCALE_DATA
            java.text.SimpleDateFormat;       <init>(java.lang.String);                                 LOCALE_DATA
            java.text.SimpleDateFormat;       format(java.util.Date);
            javax.script.ScriptEngineManager; getEngineByName(java.lang.String);                        SCRIPT_ENGINE
            javax.script.ScriptEngineManager; <init>();
            com.example.Own;                  getBytes();
            """)
    void tellsCallsApart(String owner, String signature, FindingKind expected) {
        assertEquals(Optional.ofNullable(expected),
                JdkBehaviour.of(new CodeUse.Member("run()", 1, owner, signature)));
    }
}
