package com.tankarena;

import org.eclipse.jetty.io.Content;
import org.eclipse.jetty.server.*;
import org.eclipse.jetty.server.handler.ContextHandler;
import org.eclipse.jetty.server.handler.ErrorHandler;
import org.eclipse.jetty.util.Callback;
import org.eclipse.jetty.util.thread.QueuedThreadPool;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.server.WebSocketUpgradeHandler;

import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** One headless Java process serves static assets, health, catalog and WebSockets. */
public final class WebServer implements AutoCloseable {
    private final WebConfiguration config;
    private final Server server;
    private final ServerConnector connector;
    private final WebArenaService arena;
    private final ScheduledExecutorService simulation = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "tank-arena-web-simulation"); thread.setDaemon(true); return thread;
    });
    private final Map<String, Asset> assets = new HashMap<>();
    private final AtomicBoolean healthy = new AtomicBoolean(true);
    private volatile String origin;

    WebServer(WebConfiguration config) throws IOException {
        this.config = config;
        arena = new WebArenaService(config, Clock.systemUTC());
        QueuedThreadPool pool = new QueuedThreadPool(48, 4, 30_000, new ArrayBlockingQueue<>(256));
        pool.setName("tank-arena-http");
        server = new Server(pool);
        ErrorHandler errors = new ErrorHandler();
        errors.setShowStacks(false); errors.setShowCauses(false); errors.setShowMessageInTitle(false);
        server.setErrorHandler(errors);
        HttpConfiguration http = new HttpConfiguration();
        http.setSendServerVersion(false); http.setSendXPoweredBy(false);
        http.setRequestHeaderSize(8192);
        connector = new ServerConnector(server, new HttpConnectionFactory(http));
        connector.setHost(config.bind()); connector.setPort(config.port()); connector.setIdleTimeout(10_000);
        connector.setAcceptQueueSize(64);
        server.addConnector(connector);
        server.addBean(new NetworkConnectionLimit(config.maxConnections() + 32, server));
        load("/", "index.html", "text/html; charset=utf-8");
        load("/app.js", "app.js", "text/javascript; charset=utf-8");
        load("/style.css", "style.css", "text/css; charset=utf-8");
        load("/favicon.svg", "favicon.svg", "image/svg+xml");
        assets.put("/api/catalog", new Asset(WebJson.encode(WebArenaService.catalog()).getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8"));

        ContextHandler context = new ContextHandler("/");
        WebSocketUpgradeHandler sockets = WebSocketUpgradeHandler.from(server, context, container -> {
            container.setMaxTextMessageSize(2048);
            container.setMaxBinaryMessageSize(256);
            container.setMaxFrameSize(4096);
            container.setIdleTimeout(Duration.ofSeconds(20));
            container.addMapping("/ws", (request, response, callback) -> {
                if (!Objects.equals(origin, request.getHeaders().get("Origin")) || !validHost(request.getHeaders().get("Host"))) {
                    reply(response, callback, 403, "Forbidden"); return null;
                }
                if (!arena.acceptsConnection()) { reply(response, callback, 503, "Service busy"); return null; }
                return new SocketPeer();
            });
        });
        sockets.setHandler(new Handler.Abstract() {
            @Override public boolean handle(Request request, Response response, Callback callback) {
                String path = Request.getPathInContext(request);
                headers(response);
                if (!request.getMethod().equals("GET") && !request.getMethod().equals("HEAD"))
                    return reply(response, callback, 405, "Method not allowed");
                if (path.equals("/health")) return reply(response, callback, healthy.get() ? 200 : 503, healthy.get() ? "ok" : "unavailable");
                if (!validHost(request.getHeaders().get("Host"))) return reply(response, callback, 403, "Forbidden");
                Asset asset = assets.get(path);
                if (asset == null) return reply(response, callback, 404, "Not found");
                response.getHeaders().put("Content-Type", asset.type);
                response.getHeaders().put("Content-Length", Integer.toString(asset.bytes.length));
                response.getHeaders().put("Cache-Control", path.equals("/") || path.startsWith("/api/") ? "no-store" : "no-cache");
                if (request.getMethod().equals("HEAD")) callback.succeeded();
                else response.write(true, ByteBuffer.wrap(asset.bytes), callback);
                return true;
            }
        });
        context.setHandler(sockets);
        // Check the public Host and security headers before the upgrade handler as well.
        server.setHandler(new Handler.Wrapper(context) {
            @Override public boolean handle(Request request, Response response, Callback callback) throws Exception {
                headers(response);
                return super.handle(request, response, callback);
            }
        });
        server.setStopTimeout(5000);
    }

    void start() throws Exception {
        // Production has a fixed origin. Local tests use an ephemeral port known after bind.
        origin = config.publicUrl();
        if (origin != null) arena.publicUrl(origin);
        server.start();
        if (origin == null) origin = "http://127.0.0.1:" + port();
        arena.publicUrl(origin);
        simulation.scheduleAtFixedRate(() -> {
            try { arena.tick(); }
            catch (RuntimeException failure) {
                if (healthy.getAndSet(false)) {
                    System.err.println("Tank Arena simulation stopped; restart the service.");
                    arena.close();
                    // Managed hosts restart failed processes; deployment health probes alone
                    // are not necessarily continuous runtime monitoring.
                    try { server.stop(); }
                    catch (Exception stopping) { System.err.println("Tank Arena failed to stop after a simulation fault."); }
                }
            }
        }, 0, 33_333_333, TimeUnit.NANOSECONDS);
    }
    int port() { return connector.getLocalPort(); }
    String origin() { return origin; }
    WebArenaService arena() { return arena; }
    boolean healthy() { return healthy.get(); }
    void join() throws InterruptedException { server.join(); }
    private boolean validHost(String host) { return origin != null && URI.create(origin).getRawAuthority().equalsIgnoreCase(host); }
    private void headers(Response response) {
        response.getHeaders().put("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'");
        response.getHeaders().put("Referrer-Policy", "no-referrer");
        response.getHeaders().put("X-Content-Type-Options", "nosniff");
        response.getHeaders().put("X-Frame-Options", "DENY");
        response.getHeaders().put("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        if (config.production()) response.getHeaders().put("Strict-Transport-Security", "max-age=31536000");
    }
    private boolean reply(Response response, Callback callback, int status, String message) {
        response.setStatus(status);
        response.getHeaders().put("Content-Type", "text/plain; charset=utf-8");
        response.getHeaders().put("Cache-Control", "no-store");
        Content.Sink.write(response, true, message, callback);
        return true;
    }
    private void load(String path, String file, String type) throws IOException {
        try (var input = WebServer.class.getResourceAsStream("/web/" + file)) {
            if (input == null) throw new IOException("Missing browser asset: " + file);
            assets.put(path, new Asset(input.readAllBytes(), type));
        }
    }
    @Override public void close() throws Exception {
        simulation.shutdownNow();
        arena.close();
        server.stop();
        simulation.awaitTermination(5, TimeUnit.SECONDS);
    }
    private record Asset(byte[] bytes, String type) { }

    /** At most one write is in flight, 24 control messages and one replaceable snapshot.
     * A slow reader cannot block the engine or grow an unbounded output queue.
     */
    public final class SocketPeer implements Session.Listener.AutoDemanding, WebArenaService.Peer {
        private Session session;
        private final Deque<String> control = new ArrayDeque<>();
        private String latestState;
        private boolean writing, stopped;

        @Override public void onWebSocketOpen(Session session) {
            this.session = session;
            arena.connected(this);
        }
        @Override public void onWebSocketText(String text) { arena.message(this, text); }
        @Override public void onWebSocketBinary(ByteBuffer payload, org.eclipse.jetty.websocket.api.Callback callback) {
            callback.succeed(); close(1003, "Text messages required");
        }
        @Override public void onWebSocketClose(int code, String reason) {
            synchronized (this) { stopped = true; control.clear(); latestState = null; }
            arena.disconnected(this);
        }
        @Override public void onWebSocketError(Throwable failure) { close(1011, "Connection error"); }
        @Override public void send(String text, boolean snapshot) {
            boolean overflow = false;
            synchronized (this) {
                if (stopped) return;
                if (snapshot) latestState = text;
                else if (control.size() < 24) control.addLast(text);
                else overflow = true;
            }
            if (overflow) close(1008, "Slow connection");
            else flush();
        }
        private void flush() {
            String next;
            synchronized (this) {
                if (writing || stopped) return;
                next = control.pollFirst();
                if (next == null) { next = latestState; latestState = null; }
                if (next == null) return;
                writing = true;
            }
            session.sendText(next, org.eclipse.jetty.websocket.api.Callback.from(() -> {
                synchronized (this) { writing = false; }
                flush();
            }, failure -> close(1011, "Connection error")));
        }
        @Override public void close(int code, String reason) {
            synchronized (this) { if (stopped) return; stopped = true; control.clear(); latestState = null; }
            if (session != null) session.close(code, reason, org.eclipse.jetty.websocket.api.Callback.NOOP);
        }
    }
}
