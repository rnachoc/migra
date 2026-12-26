package io.github.rnachoc.migra.shadow;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A port with one handler and a virtual thread for each request.
 *
 * @author Ignacio Rodriguez Caro
 */
final class ShadowServer implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    /** Starts to listen. Port 0 is any free one. */
    ShadowServer(int port, String path, HttpHandler handler) {
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
        } catch (IOException e) {
            throw new ShadowException("cannot listen on port " + port, e);
        }
        server.createContext(path, handler);
        server.setExecutor(threads);
        server.start();
    }

    /** Returns the port. */
    int port() {
        return server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
