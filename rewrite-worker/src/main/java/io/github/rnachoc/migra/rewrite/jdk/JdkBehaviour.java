package io.github.rnachoc.migra.rewrite.jdk;

import io.github.rnachoc.migra.rewrite.bytecode.CodeUse;
import io.github.rnachoc.migra.rewrite.finding.FindingKind;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The calls whose behavior changes with the JDK although they still compile. Each rule comes from the JDK Enhancement
 * Proposal that {@link FindingKind} names.
 *
 * @author Ignacio Rodriguez Caro
 */
public final class JdkBehaviour {

    /** Exact signatures: the same method with a charset is fine. */
    private static final Map<String, Set<String>> DEFAULT_CHARSET = Map.ofEntries(
            Map.entry("java.lang.String", Set.of("getBytes()", "<init>(byte[])", "<init>(byte[],int,int)")),
            Map.entry("java.io.InputStreamReader", Set.of("<init>(java.io.InputStream)")),
            Map.entry("java.io.OutputStreamWriter", Set.of("<init>(java.io.OutputStream)")),
            Map.entry("java.io.FileReader", Set.of("<init>(java.lang.String)", "<init>(java.io.File)",
                    "<init>(java.io.FileDescriptor)")),
            Map.entry("java.io.FileWriter", Set.of("<init>(java.lang.String)", "<init>(java.lang.String,boolean)",
                    "<init>(java.io.File)", "<init>(java.io.File,boolean)", "<init>(java.io.FileDescriptor)")),
            Map.entry("java.io.PrintStream", Set.of("<init>(java.io.OutputStream)",
                    "<init>(java.io.OutputStream,boolean)", "<init>(java.lang.String)", "<init>(java.io.File)")),
            Map.entry("java.io.PrintWriter", Set.of("<init>(java.io.OutputStream)",
                    "<init>(java.io.OutputStream,boolean)", "<init>(java.lang.String)", "<init>(java.io.File)")),
            Map.entry("java.io.ByteArrayOutputStream", Set.of("toString()")),
            Map.entry("java.util.Scanner", Set.of("<init>(java.io.InputStream)", "<init>(java.io.File)",
                    "<init>(java.nio.file.Path)", "<init>(java.nio.channels.ReadableByteChannel)")),
            Map.entry("java.util.Formatter", Set.of("<init>(java.lang.String)", "<init>(java.io.File)",
                    "<init>(java.io.OutputStream)")),
            Map.entry("java.net.URLEncoder", Set.of("encode(java.lang.String)")),
            Map.entry("java.net.URLDecoder", Set.of("decode(java.lang.String)")),
            Map.entry("java.nio.charset.Charset", Set.of("defaultCharset()")));

    /** Names only: every variant takes a locale or uses the default one. */
    private static final Map<String, Set<String>> LOCALE_DATA = Map.of(
            "java.text.SimpleDateFormat", Set.of("<init>"),
            "java.text.DateFormat", Set.of("getDateInstance", "getTimeInstance", "getDateTimeInstance", "getInstance"),
            "java.text.DateFormatSymbols", Set.of("<init>", "getInstance"),
            "java.text.DecimalFormat", Set.of("<init>"),
            "java.text.DecimalFormatSymbols", Set.of("<init>", "getInstance"),
            "java.text.NumberFormat", Set.of("getInstance", "getNumberInstance", "getIntegerInstance",
                    "getCurrencyInstance", "getPercentInstance"),
            "java.time.format.DateTimeFormatter", Set.of("ofPattern", "ofLocalizedDate", "ofLocalizedTime",
                    "ofLocalizedDateTime"),
            "java.time.format.DateTimeFormatterBuilder", Set.of("toFormatter"));

    private static final Set<String> SCRIPT_ENGINE =
            Set.of("getEngineByName", "getEngineByExtension", "getEngineByMimeType");

    /** Not meant to be created. */
    private JdkBehaviour() {
    }

    /** Returns the kind of change that a call is exposed to, if there is one. */
    public static Optional<FindingKind> of(CodeUse.Member use) {
        if (DEFAULT_CHARSET.getOrDefault(use.owner(), Set.of()).contains(use.signature())) {
            return Optional.of(FindingKind.DEFAULT_CHARSET);
        }
        if (LOCALE_DATA.getOrDefault(use.owner(), Set.of()).contains(use.name())) {
            return Optional.of(FindingKind.LOCALE_DATA);
        }
        if ("javax.script.ScriptEngineManager".equals(use.owner()) && SCRIPT_ENGINE.contains(use.name())) {
            return Optional.of(FindingKind.SCRIPT_ENGINE);
        }
        return Optional.empty();
    }
}
