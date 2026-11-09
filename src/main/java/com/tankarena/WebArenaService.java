package com.tankarena;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.*;

/** Owns browser rooms and simulation. All mutations, including ticks, use this monitor.
 * Transport writes are asynchronous and bounded; no socket I/O waits under this lock.
 */
final class WebArenaService implements AutoCloseable {
    interface Peer {
        void send(String message, boolean snapshot);
        void close(int code, String reason);
    }
    private static final GameWorld.PlayerInput IDLE = new GameWorld.PlayerInput(false, false, false, false, 0, 0, false);
    private static final long INPUT_TIMEOUT = 300, HANDSHAKE_TIMEOUT = 10_000, HEARTBEAT_TIMEOUT = 20_000;
    private static final long ROOM_IDLE_TIMEOUT = 30 * 60_000, ROOM_MAX_AGE = 4 * 60 * 60_000;
    private static final double MATCH_LIMIT = 600, STEP = 1.0 / 30;
    private static final Set<ArenaMap> VALID_MAPS = EnumSet.noneOf(ArenaMap.class);
    static {
        for (ArenaMap map : ArenaMap.values()) if (MapValidator.validate(map).isEmpty()) VALID_MAPS.add(map);
    }
    private final WebConfiguration config;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<Peer, Client> clients = new IdentityHashMap<>();
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private final Map<String, Member> resumptions = new HashMap<>();
    private final CommandRateLimiter admission = new CommandRateLimiter(12, 48);
    private String publicUrl;
    private long ticks;
    private boolean closed;

    WebArenaService(WebConfiguration config, Clock clock) { this.config = config; this.clock = clock; }
    synchronized void publicUrl(String value) { publicUrl = value; }
    synchronized boolean acceptsConnection() { return !closed && clients.size() < config.maxConnections() && admission.allow(); }
    synchronized void connected(Peer peer) {
        if (closed || clients.size() >= config.maxConnections()) { peer.close(1013, "Service busy"); return; }
        clients.put(peer, new Client(peer, now()));
        send(peer, Map.of("type", "hello", "protocol", 1));
    }
    synchronized int connectionCount() { return clients.size(); }
    synchronized int roomCount() { return rooms.size(); }

    synchronized void message(Peer peer, String text) {
        Client client = clients.get(peer);
        if (client == null) return;
        try {
            if (!client.messages.allow()) { peer.close(1008, "Rate limit"); return; }
            JsonObject o = WebJson.parse(text);
            String type = WebJson.string(o, "type", 20);
            long seq = WebJson.integer(o, "seq");
            if (seq < 0) throw new IllegalArgumentException();
            if (seq <= client.sequence) return; // Retransmission never repeats an action.
            client.sequence = seq;
            client.lastSeen = now();
            if (type.equals("ping")) {
                WebJson.fields(o, "type", "seq");
                send(peer, Map.of("type", "pong", "seq", seq));
                return;
            }
            if (!type.equals("input") && !client.commands.allow()) { fail(peer, "SLOW_DOWN"); return; }
            if (client.member == null) {
                switch (type) {
                    case "create" -> create(client, o, false);
                    case "solo" -> create(client, o, true);
                    case "join" -> join(client, o);
                    case "resume" -> resume(client, o);
                    default -> fail(peer, "JOIN_REQUIRED");
                }
                return;
            }
            Member member = client.member;
            Room room = member.room;
            room.lastActivity = now();
            switch (type) {
                case "input" -> input(member, o);
                case "select" -> {
                    WebJson.fields(o, "type", "seq", "tank");
                    if (!room.phase.equals("LOBBY")) { fail(peer, "LOBBY_ONLY"); break; }
                    member.tank = TankType.valueOf(WebJson.string(o, "tank", 16));
                    member.ready = false;
                    broadcastRoom(room);
                }
                case "ready" -> {
                    WebJson.fields(o, "type", "seq", "ready");
                    if (!room.phase.equals("LOBBY")) { fail(peer, "LOBBY_ONLY"); break; }
                    member.ready = WebJson.bool(o, "ready");
                    broadcastRoom(room);
                }
                case "map" -> {
                    WebJson.fields(o, "type", "seq", "map");
                    if (!owner(member) || !room.phase.equals("LOBBY")) { fail(peer, "HOST_LOBBY_ONLY"); break; }
                    room.map = arena(o);
                    for (Member m : room.members.values()) m.ready = false;
                    broadcastRoom(room);
                }
                case "start" -> {
                    WebJson.fields(o, "type", "seq");
                    if (!owner(member)) { fail(peer, "HOST_ONLY"); break; }
                    if (!room.phase.equals("LOBBY") || room.members.size() < 2
                            || room.members.values().stream().anyMatch(m -> !m.ready || m.client == null)) {
                        fail(peer, "NOT_READY"); break;
                    }
                    start(room);
                }
                case "invite" -> {
                    WebJson.fields(o, "type", "seq");
                    if (!owner(member) || room.solo || !room.phase.equals("LOBBY")) { fail(peer, "HOST_LOBBY_ONLY"); break; }
                    invite(room, peer);
                }
                case "pause" -> {
                    WebJson.fields(o, "type", "seq", "paused");
                    if (!room.solo || !room.phase.equals("PLAYING")) { fail(peer, "SOLO_ONLY"); break; }
                    room.paused = WebJson.bool(o, "paused");
                    member.input = IDLE;
                    broadcastRoom(room);
                }
                case "replay" -> {
                    WebJson.fields(o, "type", "seq");
                    if (!owner(member)) { fail(peer, "HOST_ONLY"); break; }
                    if (!room.phase.equals("OVER")) { fail(peer, "MATCH_RUNNING"); break; }
                    if (room.solo) start(room);
                    else {
                        room.phase = "LOBBY"; room.world = null; room.epoch = token(12);
                        for (Member m : room.members.values()) m.ready = false;
                        broadcastRoom(room);
                    }
                }
                case "leave" -> {
                    WebJson.fields(o, "type", "seq");
                    remove(member);
                    send(peer, Map.of("type", "left"));
                }
                default -> throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException invalid) {
            peer.close(1008, "Invalid message");
        }
    }

    private void create(Client client, JsonObject o, boolean solo) {
        if (solo) WebJson.fields(o, "type", "seq", "name", "tank", "map", "bots", "difficulty");
        else WebJson.fields(o, "type", "seq", "name", "tank", "map");
        ArenaMap map = arena(o);
        TankType tank = TankType.valueOf(WebJson.string(o, "tank", 16));
        String name = name(o);
        long requestedBots = solo ? WebJson.integer(o, "bots") : 0;
        if (solo && (requestedBots < 1 || requestedBots > 5)) throw new IllegalArgumentException();
        int bots = (int)requestedBots;
        DifficultyProfile difficulty = solo ? DifficultyProfile.valueOf(WebJson.string(o, "difficulty", 10)) : DifficultyProfile.NORMAL;
        if (rooms.size() >= config.maxRooms()) { fail(client.peer, "SERVICE_FULL"); return; }
        Room room = new Room(token(12), map, solo, bots, difficulty, now());
        rooms.put(room.id, room);
        attachNew(client, room, name, tank);
        if (solo) start(room);
        else { broadcastRoom(room); invite(room, client.peer); }
    }

    private void join(Client client, JsonObject o) {
        WebJson.fields(o, "type", "seq", "token", "name", "tank");
        String invitation = WebJson.string(o, "token", 32);
        String name = name(o);
        TankType tank = TankType.valueOf(WebJson.string(o, "tank", 16));
        if (!invitation.matches("[A-Za-z0-9_-]{32}")) { fail(client.peer, "INVITE_INVALID"); return; }
        String digest = hash(invitation);
        Room room = rooms.values().stream().filter(r -> digest.equals(r.inviteHash) && now() < r.inviteExpires).findFirst().orElse(null);
        if (room == null || room.solo) { fail(client.peer, "INVITE_INVALID"); return; }
        if (!room.phase.equals("LOBBY")) { fail(client.peer, "MATCH_RUNNING"); return; }
        if (room.members.size() >= 6) { fail(client.peer, "ROOM_FULL"); return; }
        attachNew(client, room, name, tank);
        room.lastActivity = now();
        broadcastRoom(room);
    }

    private void attachNew(Client client, Room room, String name, TankType tank) {
        int id = 1;
        while (room.members.containsKey(id)) id++;
        String recovery = token(32);
        Member member = new Member(room, id, name, tank, hash(recovery));
        member.client = client;
        client.member = member;
        room.members.put(id, member);
        resumptions.put(member.resumeHash, member);
        if (room.owner == 0) room.owner = id;
        send(client.peer, Map.of("type", "session", "resume", recovery, "playerId", id, "roomId", room.id));
    }

    private void resume(Client client, JsonObject o) {
        WebJson.fields(o, "type", "seq", "token");
        String recovery = WebJson.string(o, "token", 43);
        Member member = recovery.matches("[A-Za-z0-9_-]{43}") ? resumptions.get(hash(recovery)) : null;
        if (member == null || member.client == null && now() - member.disconnectedAt >= config.reconnectGrace().toMillis()) {
            if (member != null) remove(member);
            fail(client.peer, "SESSION_EXPIRED"); return;
        }
        Client previous = member.client;
        if (previous != null) {
            previous.member = null;
            clients.remove(previous.peer);
            previous.peer.close(4001, "Session resumed elsewhere");
        }
        member.client = client; client.member = member;
        member.input = IDLE;
        member.disconnectedAt = 0;
        send(client.peer, Map.of("type", "session", "resume", recovery, "playerId", member.id, "roomId", member.room.id));
        broadcastRoom(member.room);
        if (member.room.world != null) send(client.peer, state(member.room));
    }

    private void input(Member member, JsonObject o) {
        WebJson.fields(o, "type", "seq", "epoch", "keys", "x", "y");
        Room room = member.room;
        String epoch = WebJson.string(o, "epoch", 24);
        long keys = WebJson.integer(o, "keys");
        double x = WebJson.number(o, "x"), y = WebJson.number(o, "y");
        if (keys < 0 || keys > 31) throw new IllegalArgumentException();
        if (!room.phase.equals("PLAYING") || !room.epoch.equals(epoch) || room.paused) return;
        member.input = new GameWorld.PlayerInput((keys & 1) != 0, (keys & 2) != 0, (keys & 4) != 0, (keys & 8) != 0,
                Math.max(0, Math.min(room.map.getWidth(), x)), Math.max(0, Math.min(room.map.getHeight(), y)), (keys & 16) != 0);
        member.inputAt = now();
    }

    private void invite(Room room, Peer peer) {
        String invitation = token(24);
        room.inviteHash = hash(invitation);
        room.inviteExpires = now() + config.inviteLifetime().toMillis();
        send(peer, Map.of("type", "invite", "url", publicUrl + "/#invite=" + invitation, "expiresAt", room.inviteExpires));
    }

    private void start(Room room) {
        room.epoch = token(12);
        room.elapsed = 0; room.paused = false; room.phase = "PLAYING";
        room.roster.clear();
        for (Member m : room.members.values()) {
            m.input = IDLE;
            room.roster.put(m.id, m.name);
        }
        if (room.solo) {
            Member member = room.members.values().iterator().next();
            room.world = new GameWorld(member.tank, room.map);
            room.world.configureSinglePlayer(room.difficulty, room.bots);
            for (int i = 1; i <= room.bots; i++) room.roster.put(i + 1, "AI " + i);
        } else {
            List<TankType> types = new ArrayList<>(Collections.nCopies(6, null));
            for (Member m : room.members.values()) types.set(m.id - 1, m.tank);
            room.world = new GameWorld(types, room.map);
        }
        room.soloOutcome = "";
        broadcastRoom(room);
        broadcastState(room);
    }

    synchronized void disconnected(Peer peer) {
        Client client = clients.remove(peer);
        if (client == null || client.member == null) return;
        Member member = client.member;
        client.member = null;
        member.client = null; member.disconnectedAt = now(); member.input = IDLE;
        if (member.room.solo) member.room.paused = true;
        broadcastRoom(member.room);
    }

    private void remove(Member member) {
        Room room = member.room;
        if (member.client != null) member.client.member = null;
        member.client = null;
        resumptions.remove(member.resumeHash);
        room.members.remove(member.id);
        if (room.world != null && room.phase.equals("PLAYING")) room.world.killPlayer(member.id - 1);
        if (room.members.isEmpty()) { rooms.remove(room.id); return; }
        if (room.owner == member.id) room.owner = room.members.values().stream()
                .filter(m -> m.client != null).mapToInt(m -> m.id).findFirst().orElse(room.members.keySet().iterator().next());
        room.lastActivity = now();
        broadcastRoom(room);
    }

    /** Fixed-step engine; stale inputs are released even if the browser silently vanishes. */
    synchronized void tick() {
        if (closed) return;
        ticks++;
        long time = now();
        for (Client c : List.copyOf(clients.values())) {
            if (time - c.lastSeen > HEARTBEAT_TIMEOUT || c.member == null && time - c.createdAt > HANDSHAKE_TIMEOUT) {
                c.peer.close(1001, "Connection timed out");
                disconnected(c.peer);
            }
        }
        for (Room room : List.copyOf(rooms.values())) {
            for (Member m : List.copyOf(room.members.values()))
                if (m.client == null && time - m.disconnectedAt >= config.reconnectGrace().toMillis()) remove(m);
            if (!rooms.containsKey(room.id)) continue;
            if (time - room.createdAt > ROOM_MAX_AGE || !room.phase.equals("PLAYING") && time - room.lastActivity > ROOM_IDLE_TIMEOUT) {
                for (Member m : List.copyOf(room.members.values())) {
                    if (m.client != null) send(m.client.peer, Map.of("type", "expired"));
                    remove(m);
                }
                continue;
            }
            if (room.phase.equals("PLAYING") && !room.paused) {
                if (room.solo) {
                    Member m = room.members.values().iterator().next();
                    GameWorld.PlayerInput in = fresh(m, time);
                    room.world.update(STEP, in.up, in.down, in.left, in.right, in.aimX, in.aimY, in.fire);
                } else {
                    List<GameWorld.PlayerInput> inputs = new ArrayList<>(Collections.nCopies(6, IDLE));
                    for (Member m : room.members.values()) inputs.set(m.id - 1, fresh(m, time));
                    room.world.updateMultiplayer(STEP, inputs);
                }
                room.elapsed += STEP;
                MatchResult.Outcome soloOutcome = room.solo ? room.world.soloOutcome() : null;
                boolean over = room.solo ? soloOutcome != null : room.world.getAliveCount() <= 1;
                if (over || room.elapsed >= MATCH_LIMIT) {
                    room.phase = "OVER";
                    room.soloOutcome = soloOutcome == null ? "DRAW" : soloOutcome.name();
                    room.lastActivity = time;
                    broadcastRoom(room);
                    broadcastState(room);
                }
            }
            if (ticks % 2 == 0 && room.world != null && room.phase.equals("PLAYING")) broadcastState(room);
        }
    }

    private GameWorld.PlayerInput fresh(Member m, long time) { return m.client != null && time - m.inputAt <= INPUT_TIMEOUT ? m.input : IDLE; }
    private boolean owner(Member member) { return member.room.owner == member.id; }
    private ArenaMap arena(JsonObject o) {
        ArenaMap map = ArenaMap.valueOf(WebJson.string(o, "map", 24));
        if (!VALID_MAPS.contains(map)) throw new IllegalArgumentException();
        return map;
    }
    private String name(JsonObject o) { return GameRoom.sanitizeName(WebJson.string(o, "name", 20), 1); }
    private void broadcastRoom(Room room) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("type", "room"); data.put("roomId", room.id); data.put("owner", room.owner);
        data.put("solo", room.solo); data.put("phase", room.phase); data.put("epoch", room.epoch);
        data.put("paused", room.paused); data.put("map", room.map.name());
        data.put("mapData", mapData(room.map));
        data.put("players", room.members.values().stream().map(m -> Map.of("id", m.id, "name", m.name,
                "tank", m.tank.name(), "ready", m.ready, "connected", m.client != null)).toList());
        broadcast(room, WebJson.encode(data), false);
    }
    private void broadcastState(Room room) { broadcast(room, WebJson.encode(state(room)), true); }
    private void broadcast(Room room, String data, boolean snapshot) {
        for (Member m : room.members.values()) if (m.client != null) m.client.peer.send(data, snapshot);
    }

    private Map<String, Object> state(Room room) {
        GameWorld world = room.world;
        List<Object> tanks = new ArrayList<>();
        for (int i = 0; i < world.getTankCount(); i++) if (world.isSlotActive(i)) {
            Tank t = world.getTank(i);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", i + 1); row.put("name", room.roster.getOrDefault(i + 1, "Player " + (i + 1)));
            row.put("tank", t.getType().name()); row.put("x", t.getX()); row.put("y", t.getY());
            row.put("body", t.getBodyAngle()); row.put("aim", t.getTurretAngle());
            row.put("hp", t.getHealth()); row.put("maxHp", t.getMaxHealth()); row.put("regen", t.isRegenerating());
            row.put("cooldown", room.solo && i == 0 ? world.getPlayerFireTimer() : world.getPlayerFireTimer(i));
            row.put("boosts", Arrays.stream(PowerUpType.values()).mapToDouble(t::getBoostTime).toArray());
            row.put("kills", world.getKills(i)); row.put("damage", world.getPlayerDamageDealt(i));
            row.put("received", world.getPlayerDamageReceived(i)); row.put("shots", world.getPlayerShotsFired(i));
            row.put("hits", world.getPlayerShotsHit(i)); row.put("pickups", world.getPlayerPowerUpsCollected(i));
            row.put("walls", world.getPlayerWallsDestroyed(i));
            tanks.add(row);
        }
        int winner = room.elapsed >= MATCH_LIMIT && world.getAliveCount() > 1 ? 0 : world.getWinnerPlayerId();
        return Map.ofEntries(Map.entry("type", "state"), Map.entry("epoch", room.epoch), Map.entry("tick", ticks),
                Map.entry("phase", room.phase), Map.entry("paused", room.paused), Map.entry("elapsed", room.elapsed),
                Map.entry("winner", winner), Map.entry("soloOutcome", room.soloOutcome), Map.entry("tanks", tanks),
                Map.entry("protection", world.getSpawnProtection()),
                Map.entry("bullets", world.getBullets().stream().map(b -> List.of(world.getTanks().indexOf(b.getOwner()) + 1,
                        b.getX(), b.getY(), b.getAngle())).toList()),
                Map.entry("walls", world.visualWalls().stream().map(w -> w.isDestructible() ? w.getHealth() : -1).toList()),
                Map.entry("pickups", world.getPowerUps().stream().map(p -> Map.of("type", p.getType().name(), "x", p.getX(), "y", p.getY())).toList()));
    }

    static Map<String, Object> mapData(ArenaMap map) {
        return Map.of("id", map.name(), "name", map.getName(), "description", map.getDescription(),
                "width", map.getWidth(), "height", map.getHeight(),
                "spawns", MapValidator.spawns(map),
                "walls", map.createWalls().stream().map(w -> List.of(w.getX(), w.getY(), w.getWidth(), w.getHeight(), w.isDestructible() ? 1 : 0)).toList());
    }
    static Map<String, Object> catalog() {
        return Map.of("maps", Arrays.stream(ArenaMap.values()).filter(VALID_MAPS::contains).map(WebArenaService::mapData).toList(),
                "tanks", Arrays.stream(TankType.values()).map(t -> Map.of("id", t.name(), "role", t.getRole(), "health", t.getHealth(),
                        "speed", t.getSpeed(), "damage", t.getDamage(), "cooldown", t.getFireCooldown(), "barrel", t.getBarrelLength(), "scale", t.getVisualScale())).toList());
    }
    private void send(Peer peer, Object object) { peer.send(WebJson.encode(object), false); }
    private void fail(Peer peer, String code) { send(peer, Map.of("type", "error", "code", code)); }
    private long now() { return clock.millis(); }
    private String token(int bytes) { byte[] data = new byte[bytes]; random.nextBytes(data); return Base64.getUrlEncoder().withoutPadding().encodeToString(data); }
    private static String hash(String value) {
        try { return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    @Override public synchronized void close() {
        closed = true;
        for (Peer peer : List.copyOf(clients.keySet())) peer.close(1001, "Server restarting");
        clients.clear(); rooms.clear(); resumptions.clear();
    }

    private static final class Client {
        final Peer peer;
        final long createdAt;
        long lastSeen, sequence = -1;
        final CommandRateLimiter messages = new CommandRateLimiter(60, 90), commands = new CommandRateLimiter(4, 12);
        Member member;
        Client(Peer peer, long time) { this.peer = peer; createdAt = lastSeen = time; }
    }
    private static final class Member {
        final Room room;
        final int id;
        final String name, resumeHash;
        TankType tank;
        boolean ready;
        Client client;
        long disconnectedAt, inputAt;
        GameWorld.PlayerInput input = IDLE;
        Member(Room room, int id, String name, TankType tank, String resumeHash) {
            this.room = room; this.id = id; this.name = name; this.tank = tank; this.resumeHash = resumeHash;
        }
    }
    private static final class Room {
        final String id;
        final boolean solo;
        final int bots;
        final DifficultyProfile difficulty;
        final long createdAt;
        long lastActivity, inviteExpires;
        String inviteHash, epoch = "", phase = "LOBBY", soloOutcome = "";
        ArenaMap map;
        int owner;
        boolean paused;
        double elapsed;
        GameWorld world;
        final Map<Integer, Member> members = new LinkedHashMap<>();
        final Map<Integer, String> roster = new HashMap<>();
        Room(String id, ArenaMap map, boolean solo, int bots, DifficultyProfile difficulty, long time) {
            this.id = id; this.map = map; this.solo = solo; this.bots = bots; this.difficulty = difficulty;
            createdAt = lastActivity = time;
        }
    }
}
