package com.tankarena;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP and RFC 6455 clients against an ephemeral, headless Java server. */
class WebServerTest {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    @Test void servesBrowserAssetsCatalogHealthAndSecurityHeaders() throws Exception {
        try (WebServer server = new WebServer(WebConfiguration.local(0))) {
            server.start();
            for (String path : List.of("/", "/app.js", "/style.css", "/favicon.svg", "/api/catalog", "/health")) {
                var response = get(server, path);
                assertEquals(200, response.statusCode(), path);
                assertTrue(response.headers().firstValue("Content-Security-Policy").orElseThrow().contains("frame-ancestors 'none'"));
                assertEquals("no-referrer", response.headers().firstValue("Referrer-Policy").orElseThrow());
                assertTrue(response.headers().firstValue("Server").isEmpty());
            }
            assertTrue(get(server, "/").body().contains("<canvas id=\"game\""));
            JsonObject catalog = WebJson.GSON.fromJson(get(server, "/api/catalog").body(), JsonObject.class);
            assertEquals(6, catalog.getAsJsonArray("maps").size()); assertEquals(4, catalog.getAsJsonArray("tanks").size());
            assertEquals(404, get(server, "/pom.xml").statusCode());
            assertEquals(400, get(server, "/../pom.xml").statusCode(), "Jetty rejects ambiguous traversal before routing");
            assertEquals(404, get(server, "/.env").statusCode());
            assertEquals(404, get(server, "/src/main/java/com/tankarena/WebServer.java").statusCode());
            var post = HTTP.send(HttpRequest.newBuilder(URI.create(server.origin())).POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .timeout(Duration.ofSeconds(3)).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(405, post.statusCode());
        }
    }

    @Test void deniesMissingForeignAndNullWebSocketOrigins() throws Exception {
        try (WebServer server = new WebServer(WebConfiguration.local(0))) {
            server.start();
            for (String origin : List.of("https://evil.example.org", "null", server.origin() + ".evil.example.org", "")) {
                WebSocket.Builder builder = HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(3));
                if (!origin.isEmpty()) builder.header("Origin", origin);
                var failure = assertThrows(ExecutionException.class, () -> builder.buildAsync(wsUri(server), new WebSocket.Listener() {}).get(4, TimeUnit.SECONDS));
                assertInstanceOf(WebSocketHandshakeException.class, failure.getCause());
                assertEquals(403, ((WebSocketHandshakeException)failure.getCause()).getResponse().statusCode());
            }
            assertEquals(0, server.arena().connectionCount());
        }
    }

    @Test void realSixPlayerWebSocketMatchRejectsSeventhAndRecoversOnRefresh() throws Exception {
        try (WebServer server = new WebServer(WebConfiguration.local(0))) {
            server.start(); List<Peer> peers = new ArrayList<>();
            try {
                Peer host = new Peer(server); peers.add(host);
                host.command("create", "name", "Host", "tank", "ASSAULT", "map", "INDUSTRIAL_WARZONE");
                host.await("session");
                String token = host.await("invite").get("url").getAsString().split("invite=")[1];
                for (int i = 1; i < 6; i++) {
                    Peer peer = new Peer(server); peers.add(peer);
                    peer.command("join", "token", token, "name", "Guest " + i, "tank", "SCOUT");
                    assertEquals(i + 1, peer.await("session").get("playerId").getAsInt());
                }
                Peer seventh = new Peer(server); peers.add(seventh);
                seventh.command("join", "token", token, "name", "Extra", "tank", "ASSAULT");
                assertEquals("ROOM_FULL", seventh.await("error").get("code").getAsString());
                for (int i = 0; i < 6; i++) peers.get(i).command("ready", "ready", true);
                host.await(m -> m.get("type").getAsString().equals("room") && m.getAsJsonArray("players").size() == 6
                        && m.getAsJsonArray("players").asList().stream().allMatch(p -> p.getAsJsonObject().get("ready").getAsBoolean()));
                host.command("start");
                JsonObject state = host.await("state");
                String epoch = state.get("epoch").getAsString();
                for (int i = 0; i < 6; i++) {
                    JsonObject s = peers.get(i).await("state"); assertEquals(epoch, s.get("epoch").getAsString());
                    assertEquals(6, s.getAsJsonArray("tanks").size());
                    peers.get(i).command("input", "epoch", epoch, "keys", 8, "x", 900, "y", 80);
                }
                JsonObject after = host.await(m -> m.get("type").getAsString().equals("state") && m.get("elapsed").getAsDouble() > .15);
                assertTrue(after.get("tick").getAsLong() > state.get("tick").getAsLong());
                Peer departing = peers.get(5);
                String recovery = departing.session.get("resume").getAsString(); departing.close();
                Peer refreshed = new Peer(server); peers.add(refreshed);
                refreshed.command("resume", "token", recovery);
                assertEquals(6, refreshed.await("session").get("playerId").getAsInt());
                assertEquals(epoch, refreshed.await("state").get("epoch").getAsString());
                assertEquals(1, server.arena().roomCount());
                for (int i = 0; i < 5; i++) peers.get(i).command("leave");
                refreshed.await(m -> m.get("type").getAsString().equals("room") && m.get("owner").getAsInt() == 6);
                refreshed.command("leave"); refreshed.await("left");
                assertEquals(0, server.arena().roomCount());
            } finally { for (Peer p : peers) p.close(); }
        }
    }

    @Test void payloadAndBinaryLimitsCloseTheRealConnection() throws Exception {
        try (WebServer server = new WebServer(WebConfiguration.local(0))) {
            server.start();
            try (Peer text = new Peer(server)) {
                text.ws.sendText("x".repeat(2049), true).join();
                assertEquals(1009, text.closed.get(4, TimeUnit.SECONDS));
            }
            try (Peer binary = new Peer(server)) {
                binary.ws.sendBinary(ByteBuffer.wrap(new byte[10]), true).join();
                assertEquals(1003, binary.closed.get(4, TimeUnit.SECONDS));
            }
            try (Peer forged = new Peer(server)) {
                forged.command("create", "name", "Host", "tank", "ASSAULT", "map", "INDUSTRIAL_WARZONE"); forged.await("session");
                forged.command("teleport", "x", 999, "y", 999);
                assertEquals(1008, forged.closed.get(4, TimeUnit.SECONDS));
            }
        }
    }

    @Test void terminalSimulationFailureClosesRoomsAndStopsForTheHostsRestartPolicy() throws Exception {
        try (WebServer server = new WebServer(WebConfiguration.local(0))) {
            server.start();
            try (Peer solo = new Peer(server)) {
                solo.command("solo", "name", "Pilot", "tank", "ASSAULT", "map", "TRAINING_GROUNDS", "bots", 1, "difficulty", "EASY");
                solo.await("session"); solo.await("state");
                // Fault injection belongs only in the test. Production has no debug route.
                synchronized (server.arena()) {
                    var roomsField = WebArenaService.class.getDeclaredField("rooms"); roomsField.setAccessible(true);
                    Object room = ((Map<?, ?>)roomsField.get(server.arena())).values().iterator().next();
                    var worldField = room.getClass().getDeclaredField("world"); worldField.setAccessible(true); worldField.set(room, null);
                }
                assertEquals(1001, solo.closed.get(5, TimeUnit.SECONDS));
                assertFalse(server.healthy()); assertEquals(0, server.arena().roomCount());
                assertEquals(0, server.arena().connectionCount());
                CompletableFuture<Void> stopped = CompletableFuture.runAsync(() -> {
                    try { server.join(); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new CompletionException(interrupted); }
                });
                stopped.get(7, TimeUnit.SECONDS);
            }
        }
    }

    private static HttpResponse<String> get(WebServer server, String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(URI.create(server.origin() + path)).timeout(Duration.ofSeconds(3)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }
    private static URI wsUri(WebServer server) { return URI.create(server.origin().replace("http://", "ws://") + "/ws"); }

    private static final class Peer implements AutoCloseable, WebSocket.Listener {
        final WebSocket ws;
        final BlockingQueue<JsonObject> messages = new LinkedBlockingQueue<>(128);
        final CompletableFuture<Integer> closed = new CompletableFuture<>();
        final StringBuilder text = new StringBuilder();
        JsonObject session;
        long seq;
        Peer(WebServer server) throws Exception {
            ws = HTTP.newWebSocketBuilder().header("Origin", server.origin()).connectTimeout(Duration.ofSeconds(3))
                    .buildAsync(wsUri(server), this).get(4, TimeUnit.SECONDS);
            await("hello");
        }
        @Override public void onOpen(WebSocket socket) { socket.request(1); }
        @Override public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                JsonObject message = WebJson.GSON.fromJson(text.toString(), JsonObject.class); text.setLength(0);
                if (message.get("type").getAsString().equals("session")) session = message;
                if (!messages.offer(message)) { messages.poll(); messages.offer(message); }
            }
            socket.request(1); return null;
        }
        @Override public CompletionStage<?> onClose(WebSocket socket, int code, String reason) { closed.complete(code); return null; }
        @Override public void onError(WebSocket socket, Throwable failure) { closed.completeExceptionally(failure); }
        void command(String type, Object... fields) {
            Map<String, Object> message = new LinkedHashMap<>(); message.put("type", type); message.put("seq", ++seq);
            for (int i = 0; i < fields.length; i += 2) message.put((String)fields[i], fields[i + 1]);
            ws.sendText(WebJson.encode(message), true).join();
        }
        JsonObject await(String type) throws Exception { return await(m -> m.get("type").getAsString().equals(type)); }
        JsonObject await(Predicate<JsonObject> predicate) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            while (System.nanoTime() < deadline) {
                JsonObject message = messages.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                if (message != null && predicate.test(message)) return message;
            }
            throw new AssertionError("Expected WebSocket message did not arrive");
        }
        @Override public void close() {
            if (closed.isDone()) { ws.abort(); return; }
            try { if (!ws.isOutputClosed()) ws.sendClose(1000, "Test complete").join(); }
            catch (CompletionException closingRace) {
                // JDK's automatic close acknowledgement can win between the check and send.
                if (!closed.isDone() || closed.isCompletedExceptionally()) throw closingRace;
            }
        }
    }
}
