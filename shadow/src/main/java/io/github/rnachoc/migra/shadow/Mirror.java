package io.github.rnachoc.migra.shadow;

import io.github.rnachoc.migra.verifier.compare.AnswerComparator;
import io.github.rnachoc.migra.verifier.compare.Difference;
import io.github.rnachoc.migra.verifier.traffic.Answer;
import io.github.rnachoc.migra.verifier.traffic.Body;
import io.github.rnachoc.migra.verifier.traffic.Exchange;
import io.github.rnachoc.migra.verifier.traffic.Request;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Sends the requests again to the new version and compares the answers. It works on one at a time, in the order in which
 * the old version answered, because the order of the writes decides what the reads see. The clients never wait for it.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Mirror implements AutoCloseable {

    private final Upstream candidate;
    private final AnswerComparator comparator;
    private final Operations operations;
    private final DivergencePublisher publisher;
    private final Consumer<Exchange> keeper;
    private final long maxBytes;
    private final BlockingQueue<Mirrored> queue = new LinkedBlockingQueue<>();
    private final Map<String, Long> used = new TreeMap<>();
    private final Map<String, Long> differentByName = new TreeMap<>();
    private final Thread worker;

    private long queuedBytes;
    private long requests;
    private long pending;
    private long compared;
    private long different;
    private long uncertain;
    private long notMirrored;
    private boolean outOfSync;
    /** Only the worker uses it. */
    private boolean dataDiffers;

    /**
     * Creates it and starts its thread.
     *
     * @param keeper   gets each request that had another answer, with the answer of the old version
     * @param maxBytes how much the requests that wait may need in memory
     */
    Mirror(Upstream candidate, AnswerComparator comparator, Operations operations, DivergencePublisher publisher,
           Consumer<Exchange> keeper, long maxBytes) {
        this.candidate = candidate;
        this.comparator = comparator;
        this.operations = operations;
        this.publisher = publisher;
        this.keeper = keeper;
        this.maxBytes = maxBytes;
        this.worker = Thread.ofPlatform().name("mirror").daemon().start(this::work);
    }

    /** Takes a request that the old version answered. It never waits: without space, the new version misses it. */
    synchronized void add(Mirrored mirrored) {
        requests++;
        if (outOfSync || queuedBytes + mirrored.size() > maxBytes) {
            miss(mirrored.call());
            return;
        }
        queuedBytes += mirrored.size();
        pending++;
        queue.add(mirrored);
    }

    /** Notes a request that the new version cannot get. After a write, the two databases are not the same any more. */
    synchronized void skip(Call call) {
        requests++;
        miss(call);
    }

    /** Counts a request that the new version misses. */
    private void miss(Call call) {
        notMirrored++;
        outOfSync |= call.writes();
    }

    /** Returns what it saw until now. */
    synchronized Traffic traffic() {
        return new Traffic(requests, compared, different, uncertain, notMirrored, outOfSync, pending,
                publisher.failures(), operations.names(), new TreeMap<>(used), new TreeMap<>(differentByName));
    }

    /** Works on the queue until the end. */
    private void work() {
        try {
            for (long number = 1; true; number++) {
                Mirrored mirrored = queue.take();
                try {
                    if (!isOutOfSync()) {
                        check(String.valueOf(number), mirrored);
                    }
                } catch (RuntimeException e) {
                    fail(e);
                }
                done(mirrored);
            }
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }

    /** Says whether a comparison makes no sense any more. */
    private synchronized boolean isOutOfSync() {
        return outOfSync;
    }

    /** Stops the comparison after an error of this program, so that nobody promotes a version that was not compared. */
    private synchronized void fail(RuntimeException e) {
        System.err.println("shadow: the comparison stopped: " + e);
        outOfSync = true;
    }

    /** Frees the space of a request. */
    private synchronized void done(Mirrored mirrored) {
        queuedBytes -= mirrored.size();
        pending--;
    }

    /** Sends one request to the new version and compares. */
    private void check(String id, Mirrored mirrored) throws InterruptedException {
        Call call = mirrored.call();
        Answer actual = send(call);
        Request request = new Request(id, call.method(), call.target(), call.user(), call.headers().getFirst("Accept"),
                call.headers().getFirst("Content-Type"), call.body().length == 0 ? null : Body.of(call.body()),
                "seen in real traffic");
        List<Difference> differences = comparator.compare(request, mirrored.expected(), actual);
        String operation = operations.nameOf(call);
        count(operation, !differences.isEmpty(), mirrored.uncertain());
        if (!differences.isEmpty()) {
            keeper.accept(new Exchange(request, mirrored.expected(), null));
            publisher.publish(new Divergence(id, operation, mirrored.uncertain(), dataDiffers,
                    mirrored.expected().status(), actual.status(), differences.stream().map(Difference::where).toList()));
            dataDiffers |= call.writes() && mirrored.expected().status() != actual.status();
        }
    }

    /** Counts a comparison. */
    private synchronized void count(String operation, boolean isDifferent, boolean isUncertain) {
        compared++;
        used.merge(operation, 1L, Long::sum);
        if (isDifferent && isUncertain) {
            uncertain++;
        } else if (isDifferent) {
            different++;
            differentByName.merge(operation, 1L, Long::sum);
        }
    }

    /** Returns the answer of the new version, also when there is none. */
    private Answer send(Call call) throws InterruptedException {
        try {
            HttpResponse<InputStream> response = candidate.send(call, BodyPublishers.ofByteArray(call.body()));
            try (InputStream body = response.body()) {
                return Answer.of(response.statusCode(), response.headers(), body.readAllBytes());
            }
        } catch (IOException e) {
            return Answer.none(e);
        }
    }

    @Override
    public void close() {
        worker.interrupt();
    }
}
