package io.github.rnachoc.migra.verifier;

import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import io.github.rnachoc.migra.verifier.traffic.Sender;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * How long an application needs to answer. It repeats the first reads of the recording, one at a time, because they
 * change nothing and every round sees the same data.
 *
 * @param reads     how many different requests a round has
 * @param rounds    how many rounds counted
 * @param p95Micros the 95th percentile of each round, in microseconds
 * @author Ignacio Rodriguez Caro
 */
public record Latency(int reads, int rounds, List<Long> p95Micros) {

    private static final Set<String> READS = Set.of("GET", "HEAD", "OPTIONS");
    private static final int PERCENTILE = 95;
    private static final int HUNDRED = 100;
    private static final int NANOS_PER_MICRO = 1000;

    /** Measures some rounds, after others that only warm up the application. */
    static Latency measure(List<Exchange> recording, Sender sender, int warmUp, int rounds, LongSupplier nanoTime) {
        List<Request> reads = reads(recording);
        if (reads.isEmpty() || rounds < 1) {
            throw new VerifierException("there is no read to measure");
        }
        List<Long> results = new ArrayList<>();
        for (int round = 0; round < warmUp + rounds; round++) {
            long result = round(reads, sender, nanoTime);
            if (round >= warmUp) {
                results.add(result);
            }
        }
        return new Latency(reads.size(), rounds, List.copyOf(results));
    }

    /** Returns the reads that had a success, up to the first change. Later ones can ask for what a change created. */
    private static List<Request> reads(List<Exchange> recording) {
        return recording.stream().takeWhile(it -> READS.contains(it.request().method()))
                .filter(it -> it.unstable() == null && it.answer().succeeded())
                .map(Exchange::request).filter(it -> "GET".equals(it.method())).toList();
    }

    /** Sends each read once and returns the percentile of the times. */
    private static long round(List<Request> reads, Sender sender, LongSupplier nanoTime) {
        long[] micros = new long[reads.size()];
        for (int i = 0; i < micros.length; i++) {
            long start = nanoTime.getAsLong();
            sender.send(reads.get(i));
            micros[i] = (nanoTime.getAsLong() - start) / NANOS_PER_MICRO;
        }
        Arrays.sort(micros);
        // The nearest rank: the smallest time that is at least as long as 95 of each 100.
        return micros[(PERCENTILE * micros.length + HUNDRED - 1) / HUNDRED - 1];
    }
}
