package io.github.rnachoc.migra.verifier.traffic;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.net.http.HttpHeaders;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What the application answered.
 *
 * @param status  status code, or 0 when there was no answer
 * @param headers values of each header by its name in lower case
 * @param error   why there was no answer, or {@code null}
 * @author Ignacio Rodriguez Caro
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Answer(int status, SortedMap<String, List<String>> headers, Body body, String error) {

    /** They describe the connection or the moment, not the answer. */
    private static final Set<String> NOT_RECORDED =
            Set.of("date", "connection", "keep-alive", "transfer-encoding", "content-length");

    /** Creates one from what came over HTTP. A cookie keeps its name, its attributes and whether it has a value. */
    public static Answer of(int status, HttpHeaders headers, byte[] body) {
        SortedMap<String, List<String>> recorded = new TreeMap<>();
        headers.map().forEach((name, values) -> {
            String key = name.toLowerCase(Locale.ROOT);
            if (!NOT_RECORDED.contains(key)) {
                recorded.put(key, "set-cookie".equals(key)
                        ? values.stream().map(value -> value.replaceFirst("^([^=;]*)=[^;]+", "$1=*")).toList() : List.copyOf(values));
            }
        });
        return new Answer(status, recorded, Body.of(body), null);
    }

    /** Describes that there was no answer, or only a part of one. */
    public static Answer none(Throwable cause) {
        return new Answer(0, new TreeMap<>(), Body.of(new byte[0]), cause.getClass().getSimpleName());
    }

    /** Says whether the status is a success. */
    public boolean succeeded() {
        return status >= 200 && status < 300;
    }
}
