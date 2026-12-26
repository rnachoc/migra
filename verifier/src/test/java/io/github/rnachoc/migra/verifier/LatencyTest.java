package io.github.rnachoc.migra.verifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Tests the measure of the time with a clock that the test moves.
 *
 * @author Ignacio Rodriguez Caro
 */
class LatencyTest {

    private final List<String> sent = new ArrayList<>();
    private long now;

    /** The rounds that warm up do not count, and each other round has its percentile. */
    @Test
    void measuresTheReadsOfEachRound() {
        List<Exchange> recording = IntStream.rangeClosed(1, 20).mapToObj(i -> exchange("GET", "/" + i, 200)).toList();

        Latency latency = Latency.measure(recording, this::answer, 1, 2, () -> now);

        // Request 19 of 20 is the one of the percentile. Each round is slower than the one before.
        assertEquals(new Latency(20, 2, List.of(119L, 219L)), latency);
        assertEquals(60, sent.size());
    }

    /** Only reads with a success before the first change are sent. */
    @Test
    void leavesOutWhatDependsOnAChange() {
        List<Exchange> recording = Stream.of(exchange("GET", "/1", 200), exchange("HEAD", "/1", 200),
                exchange("GET", "/2", 404), exchange("POST", "/3", 201), exchange("GET", "/3", 200)).toList();

        assertEquals(1, Latency.measure(recording, this::answer, 0, 1, () -> now).reads());
        assertEquals(List.of("/1"), sent);
    }

    /** Without a read there is no measure, and that is not a good result. */
    @Test
    void refusesARecordingWithoutReads() {
        List<Exchange> recording = List.of(exchange("POST", "/1", 201));
        assertThrows(VerifierException.class, () -> Latency.measure(recording, this::answer, 0, 1, () -> now));
    }

    /** Answers in as many microseconds as the number in the path, and 100 more in each round. */
    private Answer answer(Request request) {
        long round = sent.stream().filter(request.path()::equals).count();
        sent.add(request.path());
        now += 1000 * (100 * round + Long.parseLong(request.path().substring(1)));
        return new Answer(200, new TreeMap<>(), Body.of(new byte[0]), null);
    }

    /** Returns a recorded request with its status. */
    private static Exchange exchange(String method, String path, int status) {
        return new Exchange(new Request("r", method, path, null, null, null, null, "test"),
                new Answer(status, new TreeMap<>(), Body.of(new byte[0]), null), null);
    }
}
