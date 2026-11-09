package com.tankarena;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Deterministic room lifecycle and authority tests with the real v1.3 simulation. */
class WebArenaServiceTest {
    @Test void sixPlayersCapacityPermissionsReadinessAndSnapshots() {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false);
            String token = host.invitation();
            List<Peer> peers = new ArrayList<>(List.of(host));
            for (int i = 1; i < 6; i++) peers.add(f.join(token));
            Peer seventh = f.join(token);
            assertEquals("ROOM_FULL", seventh.last("error").get("code").getAsString());
            assertEquals(6, host.last("room").getAsJsonArray("players").size());
            Peer guest = peers.get(1);
            guest.command("start"); assertEquals("HOST_ONLY", guest.last("error").get("code").getAsString());
            guest.command("map", "map", "DESERT_OUTPOST"); assertEquals("HOST_LOBBY_ONLY", guest.last("error").get("code").getAsString());
            host.command("start"); assertEquals("NOT_READY", host.last("error").get("code").getAsString());
            for (Peer p : peers) p.command("ready", "ready", true);
            host.command("start");
            assertEquals("PLAYING", host.last("room").get("phase").getAsString());
            assertEquals(6, host.last("state").getAsJsonArray("tanks").size());
            String epoch = host.last("room").get("epoch").getAsString();
            peers.get(5).command("input", "epoch", epoch, "keys", 8, "x", 99_999, "y", -99_999);
            double before = host.last("state").getAsJsonArray("tanks").get(5).getAsJsonObject().get("x").getAsDouble();
            for (int i = 0; i < 6; i++) f.engine.tick();
            double after = host.last("state").getAsJsonArray("tanks").get(5).getAsJsonObject().get("x").getAsDouble();
            assertTrue(after >= before);
            assertEquals(host.last("state"), peers.get(5).last("state"), "All players receive the same authoritative state");
            String wire = host.last("state").toString();
            assertFalse(wire.contains("127.0.0.1")); assertFalse(wire.contains("resume")); assertFalse(wire.contains("invite"));
            assertFalse(wire.contains("Infinity"));
        }
    }

    @Test void invitationsAreHighEntropyExpiringRevocableAndNeverUseRequestHosts() {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false);
            String initial = host.invitation();
            assertTrue(initial.matches("[A-Za-z0-9_-]{32}"));
            assertTrue(host.last("invite").get("url").getAsString().startsWith("https://arena.example.org/#invite="));
            host.command("invite");
            assertNotEquals(initial, host.invitation());
            assertEquals("INVITE_INVALID", f.join(initial).last("error").get("code").getAsString());
            String active = host.invitation();
            f.clock.advance(Duration.ofMinutes(30));
            assertEquals("INVITE_INVALID", f.join(active).last("error").get("code").getAsString());
            assertEquals(1, f.engine.roomCount());
        }
    }

    @Test void refreshRecoversIdentityAndReplacesTheOldConnection() {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false), guest = f.join(host.invitation());
            String resume = guest.last("session").get("resume").getAsString();
            Peer refresh = f.peer(); refresh.command("resume", "token", resume);
            assertEquals(4001, guest.closeCode);
            assertEquals(2, refresh.last("session").get("playerId").getAsInt());
            assertEquals(2, refresh.last("room").getAsJsonArray("players").size());
            guest.command("ready", "ready", true);
            assertFalse(host.last("room").getAsJsonArray("players").get(1).getAsJsonObject().get("ready").getAsBoolean());
            f.engine.disconnected(refresh);
            Peer reconnect = f.peer(); reconnect.command("resume", "token", resume);
            assertEquals(2, reconnect.last("session").get("playerId").getAsInt());
            f.engine.disconnected(reconnect); f.clock.advance(Duration.ofSeconds(46));
            Peer expired = f.peer(); expired.command("resume", "token", resume);
            assertEquals("SESSION_EXPIRED", expired.last("error").get("code").getAsString());
            assertEquals(1, host.last("room").getAsJsonArray("players").size());
        }
    }

    @Test void departedOwnerMigratesAndEmptyRoomsReleaseCapacity() {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false), guest = f.join(host.invitation());
            host.command("leave");
            assertEquals(2, guest.last("room").get("owner").getAsInt());
            assertEquals(1, f.engine.roomCount());
            guest.command("leave"); assertEquals(0, f.engine.roomCount());
            Peer stolen = f.peer(); stolen.command("resume", "token", host.last("session").get("resume").getAsString());
            assertEquals("SESSION_EXPIRED", stolen.last("error").get("code").getAsString());
        }
    }

    @Test void staleInputsExpireAndReplayedSequenceOrMatchEpochCannotAct() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false), guest = f.join(host.invitation());
            host.command("ready", "ready", true); guest.command("ready", "ready", true); host.command("start");
            String epoch = host.last("room").get("epoch").getAsString();
            GameWorld world = f.world(host);
            world.getTank(0).moveTo(80, 80);
            host.command("input", "epoch", epoch, "keys", 8, "x", 800, "y", 80);
            f.engine.tick(); assertTrue(world.getTank(0).getX() > 80);
            double x = world.getTank(0).getX();
            f.clock.advance(Duration.ofMillis(301)); f.engine.tick(); assertEquals(x, world.getTank(0).getX());
            host.command("input", "epoch", "old-match", "keys", 8, "x", 800, "y", 80);
            f.engine.tick(); assertEquals(x, world.getTank(0).getX());
            long last = host.sequence;
            JsonObject replay = new JsonObject(); replay.addProperty("type", "input"); replay.addProperty("seq", last);
            replay.addProperty("epoch", epoch); replay.addProperty("keys", 8); replay.addProperty("x", 800); replay.addProperty("y", 80);
            f.engine.message(host, replay.toString()); f.engine.tick(); assertEquals(x, world.getTank(0).getX());
            host.command("input", "epoch", epoch, "keys", 8, "x", 800, "y", 80);
            f.engine.tick(); assertTrue(world.getTank(0).getX() > x);
        }
    }

    @Test void soloPausesOnDisconnectAndResumesWithoutLosingWorld() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer solo = f.create(true); GameWorld world = f.world(solo);
            assertEquals(3, world.getBotCount());
            solo.command("pause", "paused", true);
            for (int i = 0; i < 30; i++) f.engine.tick();
            assertEquals(0, solo.last("state").get("elapsed").getAsDouble());
            solo.command("pause", "paused", false);
            f.engine.tick(); f.engine.tick(); assertTrue(solo.last("state").get("elapsed").getAsDouble() > 0);
            f.engine.disconnected(solo); double x = world.getTank(1).getX();
            for (int i = 0; i < 30; i++) f.engine.tick(); assertEquals(x, world.getTank(1).getX());
            Peer refresh = f.peer(); refresh.command("resume", "token", solo.last("session").get("resume").getAsString());
            assertTrue(refresh.last("room").get("paused").getAsBoolean()); assertSame(world, f.world(refresh));
            refresh.command("pause", "paused", false); f.engine.tick();
            assertTrue(refresh.last("room").has("mapData"));
        }
    }

    @ParameterizedTest @ValueSource(strings = {"VICTORY", "DEFEAT", "DRAW"})
    void soloOutcomesAndReplayResetAuthoritativeWorld(String outcome) throws Exception {
        try (Fixture f = new Fixture()) {
            Peer solo = f.create(true); GameWorld world = f.world(solo);
            if (!outcome.equals("VICTORY")) world.killPlayer(0);
            if (!outcome.equals("DEFEAT")) for (int i = 1; i < world.getTankCount(); i++) world.killPlayer(i);
            f.engine.tick();
            assertEquals("OVER", solo.last("state").get("phase").getAsString());
            assertEquals(outcome, solo.last("state").get("soloOutcome").getAsString());
            String epoch = solo.last("state").get("epoch").getAsString();
            solo.command("replay");
            assertEquals("PLAYING", solo.last("room").get("phase").getAsString());
            assertNotEquals(epoch, solo.last("state").get("epoch").getAsString());
            assertEquals(4, f.world(solo).getAliveCount()); assertNotSame(world, f.world(solo));
        }
    }

    @Test void multiplayerEliminationDrawAndReturnToLobby() throws Exception {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false), guest = f.join(host.invitation());
            host.command("ready", "ready", true); guest.command("ready", "ready", true); host.command("start");
            f.world(host).killPlayer(1); f.engine.tick();
            assertEquals(1, host.last("state").get("winner").getAsInt());
            host.command("replay"); assertEquals("LOBBY", guest.last("room").get("phase").getAsString());
            assertFalse(guest.last("room").getAsJsonArray("players").get(1).getAsJsonObject().get("ready").getAsBoolean());
            host.command("ready", "ready", true); guest.command("ready", "ready", true); host.command("start");
            f.world(host).killPlayer(0); f.world(host).killPlayer(1); f.engine.tick();
            assertEquals("OVER", host.last("state").get("phase").getAsString());
            assertEquals(0, host.last("state").get("winner").getAsInt());
        }
    }

    @ParameterizedTest @ValueSource(strings = {
            "{\"type\":\"input\",\"seq\":2,\"epoch\":\"x\",\"keys\":0,\"x\":\"NaN\",\"y\":0}",
            "{\"type\":\"input\",\"seq\":2,\"epoch\":\"x\",\"keys\":32,\"x\":0,\"y\":0}",
            "{\"type\":\"input\",\"seq\":2,\"epoch\":\"x\",\"keys\":0,\"x\":1e999,\"y\":0}",
            "{\"type\":\"ready\",\"seq\":2,\"ready\":\"true\"}",
            "{\"type\":\"damage\",\"seq\":2,\"playerId\":2,\"damage\":999}",
            "{\"type\":\"ready\",\"seq\":2,\"ready\":true,\"playerId\":2}",
            "[]", "null", "{\"type\":\"ping\",\"seq\":1.5}", "{\"type\":\"ping\",\"seq\":-1}", "{bad}",
            "{\"type\":\"ping\",\"seq\":2} trailing" })
    void forgedMalformedAndNonfiniteMessagesCloseWithoutMutatingWorld(String payload) {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false);
            f.engine.message(host, payload);
            assertEquals(1008, host.closeCode);
        }
    }

    @Test void nestedOversizedRateFloodAndUnauthenticatedTimeoutAreBounded() {
        try (Fixture f = new Fixture()) {
            Peer nested = f.peer(); f.engine.message(nested, "[".repeat(10) + "0" + "]".repeat(10)); assertEquals(1008, nested.closeCode);
            Peer large = f.peer(); f.engine.message(large, "x".repeat(2049)); assertEquals(1008, large.closeCode);
            Peer flood = f.peer(); for (int i = 0; i < 110 && flood.closeCode == 0; i++) flood.command("ping"); assertEquals(1008, flood.closeCode);
            Peer idle = f.peer(); f.clock.advance(Duration.ofSeconds(11)); f.engine.tick(); assertEquals(1001, idle.closeCode);
        }
    }

    @Test void productionRejectsUnsafeOriginsAndRequiresExplicitTlsProxy() {
        assertThrows(IllegalArgumentException.class, () -> WebConfiguration.from(Map.of("TANKARENA_MODE", "production")));
        for (String url : List.of("http://arena.example.org", "https://127.0.0.1", "https://192.168.1.5", "https://localhost", "https://arena.local", "https://arena.example.org/path", "https://user@arena.example.org", "https://arena.example.org/?token=secret"))
            assertThrows(IllegalArgumentException.class, () -> new WebConfiguration(true, "0.0.0.0", 8080, url, 48, 8, Duration.ofMinutes(30), Duration.ofSeconds(45)));
        WebConfiguration c = WebConfiguration.from(Map.of("TANKARENA_MODE", "production", "TANKARENA_BEHIND_TLS_PROXY", "true", "TANKARENA_PUBLIC_URL", "https://arena.example.org", "PORT", "8080"));
        assertEquals("https://arena.example.org", c.publicUrl());
    }

    @Test void timeLimitProducesAnAuthoritativeDrawWithoutAnInventedWinner() {
        try (Fixture f = new Fixture()) {
            Peer host = f.create(false), guest = f.join(host.invitation());
            host.command("ready", "ready", true); guest.command("ready", "ready", true); host.command("start");
            for (int i = 0; i < 18_002; i++) f.engine.tick();
            assertEquals("OVER", host.last("state").get("phase").getAsString());
            assertEquals(0, host.last("state").get("winner").getAsInt());
            assertTrue(host.last("state").get("elapsed").getAsDouble() >= 600);
            assertEquals(host.last("state"), guest.last("state"));
        }
    }

    @Test void roomAndConnectionCapsRejectNewWorkAndAreReleasedOnLeave() {
        try (Fixture f = new Fixture()) {
            List<Peer> owners = new ArrayList<>();
            for (int i = 0; i < 8; i++) owners.add(f.create(false));
            assertEquals(8, f.engine.roomCount());
            Peer full = f.create(false); assertEquals("SERVICE_FULL", full.last("error").get("code").getAsString());
            owners.get(0).command("leave");
            assertNotNull(f.create(false).last("session")); assertEquals(8, f.engine.roomCount());
            Peer excess = null;
            for (int i = f.engine.connectionCount(); i <= 48; i++) excess = f.peer();
            assertEquals(1013, excess.closeCode); assertEquals(48, f.engine.connectionCount());
        }
    }

    private static final class MutableClock extends Clock {
        Instant instant = Instant.parse("2026-11-09T00:00:00Z");
        void advance(Duration duration) { instant = instant.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return instant; }
    }
    private static final class Fixture implements AutoCloseable {
        final MutableClock clock = new MutableClock();
        final WebArenaService engine = new WebArenaService(WebConfiguration.local(0), clock);
        Fixture() { engine.publicUrl("https://arena.example.org"); }
        Peer peer() { Peer p = new Peer(engine); engine.connected(p); return p; }
        Peer create(boolean solo) {
            Peer p = peer();
            if (solo) p.command("solo", "name", "Commander", "tank", "ASSAULT", "map", "INDUSTRIAL_WARZONE", "bots", 3, "difficulty", "NORMAL");
            else p.command("create", "name", "Commander", "tank", "ASSAULT", "map", "INDUSTRIAL_WARZONE");
            return p;
        }
        Peer join(String token) { Peer p = peer(); p.command("join", "token", token, "name", "Guest", "tank", "SCOUT"); return p; }
        GameWorld world(Peer p) throws Exception {
            Field rooms = WebArenaService.class.getDeclaredField("rooms"); rooms.setAccessible(true);
            Object room = ((Map<?, ?>)rooms.get(engine)).get(p.last("session").get("roomId").getAsString());
            Field world = room.getClass().getDeclaredField("world"); world.setAccessible(true); return (GameWorld)world.get(room);
        }
        @Override public void close() { engine.close(); }
    }
    private static final class Peer implements WebArenaService.Peer {
        final WebArenaService engine;
        final Map<String, JsonObject> latest = new HashMap<>();
        long sequence;
        int closeCode;
        Peer(WebArenaService engine) { this.engine = engine; }
        void command(String type, Object... fields) {
            Map<String, Object> m = new LinkedHashMap<>(); m.put("type", type); m.put("seq", ++sequence);
            for (int i = 0; i < fields.length; i += 2) m.put((String)fields[i], fields[i + 1]);
            engine.message(this, WebJson.encode(m));
        }
        JsonObject last(String type) { assertNotNull(latest.get(type), "Missing message " + type); return latest.get(type); }
        String invitation() { return last("invite").get("url").getAsString().split("invite=")[1]; }
        @Override public void send(String text, boolean snapshot) { JsonObject m = WebJson.GSON.fromJson(text, JsonObject.class); latest.put(m.get("type").getAsString(), m); }
        @Override public void close(int code, String reason) { closeCode = code; engine.disconnected(this); }
    }
}
