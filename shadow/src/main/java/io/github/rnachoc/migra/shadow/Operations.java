package io.github.rnachoc.migra.shadow;

import io.github.rnachoc.migra.verifier.endpoint.Endpoint;
import java.util.Comparator;
import java.util.List;

/**
 * The operations that the code of the old version declares. They give each request a name without the data of a client.
 *
 * @author Ignacio Rodriguez Caro
 */
final class Operations {

    /** A request that no operation takes, such as one for a file. */
    static final String OTHER = "other";

    private final List<Endpoint> endpoints;

    /** Keeps the operations. A path without variables wins over one with them, as in Spring. */
    Operations(List<Endpoint> endpoints) {
        this.endpoints = endpoints.stream().sorted(Comparator.comparing(Endpoint::hasVariables)).toList();
    }

    /** Returns the name of the operation for a request, such as {@code GET /orders/{id}}. */
    String nameOf(Call call) {
        // Old versions of Spring also take a slash or an extension at the end.
        String path = call.path().replaceFirst("(?<=.)/$", "").replaceFirst("\\.(json|xml)$", "");
        String method = "HEAD".equals(call.method()) ? "GET" : call.method();
        return endpoints.stream().filter(it -> it.matches(method, call.path()) || it.matches(method, path))
                .findFirst().map(Endpoint::key).orElse(OTHER);
    }

    /** Returns the names of all of them. */
    List<String> names() {
        return endpoints.stream().map(Endpoint::key).sorted().toList();
    }
}
