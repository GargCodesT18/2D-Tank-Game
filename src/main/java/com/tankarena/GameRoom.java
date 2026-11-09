package com.tankarena;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Represents a logical match room within the central Tank Arena server.
 * Tracks players, slot ownership, tank selection, ready states, arena, and match lifecycle.
 * Stable player IDs occupy six independent slots; departures never renumber survivors.
 */
final class GameRoom {
    static final int MAX_PLAYERS = 6;
    static final int MIN_PLAYERS_TO_START = 2;

    private final String roomCode;
    private final CopyOnWriteArrayList<RoomMember> members = new CopyOnWriteArrayList<>();
    private volatile int ownerPlayerId = 1;
    private volatile ArenaMap arena = ArenaMap.TRAINING_GROUNDS;
    private volatile boolean matchStarted;
    private volatile boolean matchStarting;
    private volatile long countdownGeneration;
    private volatile GameWorld world;
    private volatile double elapsed;
    private final boolean validMap;

    GameRoom(String roomCode, ArenaMap initialArena) {
        this.roomCode = roomCode;
        if (initialArena != null) {
            this.arena = initialArena;
        }
        validMap = MapValidator.validate(this.arena).isEmpty();
    }

    String getRoomCode() {
        return roomCode;
    }

    ArenaMap getArena() {
        return arena;
    }

    synchronized boolean setArena(int requestingPlayerId, ArenaMap newArena) {
        if (requestingPlayerId != ownerPlayerId || findMember(requestingPlayerId) == null || matchStarted || matchStarting) return false;
        if (newArena != null) {
            if (!MapValidator.validate(newArena).isEmpty()) return false;
            if (arena == newArena) return true;
            this.arena = newArena;
            for (RoomMember member : members) member.ready = false;
            broadcast(buildRoomStateMessage());
            return true;
        }
        return false;
    }

    int getOwnerPlayerId() {
        return ownerPlayerId;
    }

    boolean isMatchStarted() {
        return matchStarted;
    }

    boolean isMatchStarting() {
        return matchStarting;
    }

    synchronized void setMatchStarting(boolean starting) {
        countdownGeneration++;
        this.matchStarting = starting;
    }
    long getCountdownGeneration() { return countdownGeneration; }
    boolean isCountdownCurrent(long generation) { return matchStarting && generation == countdownGeneration; }

    void setMatchStarted(boolean started) {
        this.matchStarted = started;
    }

    GameWorld getWorld() {
        return world;
    }

    void setWorld(GameWorld world) {
        this.world = world;
    }

    double getElapsed() {
        return elapsed;
    }

    void addElapsed(double dt) {
        this.elapsed += dt;
    }

    void resetElapsed() {
        this.elapsed = 0;
    }

    List<RoomMember> getMembers() {
        return List.copyOf(members);
    }

    int getPlayerCount() {
        return members.size();
    }

    /**
     * Adds a new player into the room if not full and not in match.
     * Returns assigned player ID (1..6) or -1 if full/invalid.
     */
    synchronized int addMember(MultiplayerServer.ClientSession session, TankType tankType) {
        if (members.size() >= MAX_PLAYERS || matchStarted || matchStarting) {
            return -1;
        }
        if(session!=null && members.stream().anyMatch(m->m.session==session))return -1;
        // Find the first vacant stable slot.
        boolean[] used = new boolean[MAX_PLAYERS + 1];
        for (RoomMember m : members) {
            used[m.playerId] = true;
        }
        int assignedId = -1;
        for (int i = 1; i <= MAX_PLAYERS; i++) {
            if (!used[i]) {
                assignedId = i;
                break;
            }
        }
        if (assignedId == -1) return -1;

        TankType effectiveTank = (tankType != null) ? tankType : TankType.ASSAULT;
        RoomMember member = new RoomMember(assignedId, session, effectiveTank);
        members.add(member);
        member.input = new GameWorld.PlayerInput(false,false,false,false,arena.getWidth()/2,arena.getHeight()/2,false);

        // First member becomes owner
        if (members.size() == 1) {
            ownerPlayerId = assignedId;
        }

        broadcast(buildRoomStateMessage());
        return assignedId;
    }

    /**
     * Removes a player by their player ID. Handles owner migration or room emptying.
     */
    synchronized boolean removeMember(int playerId) {
        RoomMember found = null;
        for (RoomMember m : members) {
            if (m.playerId == playerId) {
                found = m;
                break;
            }
        }
        if (found == null) return false;

        members.remove(found);
        if (ownerPlayerId == playerId && !members.isEmpty()) ownerPlayerId = members.get(0).playerId;

        if (matchStarted) {
            // The simulation thread reconciles disconnected slots on its next tick.
            broadcast("PLAYER_DISCONNECTED|" + playerId);
            broadcast(buildRoomStateMessage());
            if (members.isEmpty()) matchStarted = false;
        } else {
            // Lobby mode: if owner left, pass ownership to next player
            if (ownerPlayerId == playerId && !members.isEmpty()) {
                ownerPlayerId = members.get(0).playerId;
            }
            setMatchStarting(false);
            broadcast(buildRoomStateMessage());
        }

        return true;
    }

    synchronized RoomMember findMember(int playerId) {
        for (RoomMember m : members) {
            if (m.playerId == playerId) return m;
        }
        return null;
    }

    synchronized boolean updateTank(int playerId, TankType tankType) {
        if (matchStarted || matchStarting || tankType == null) return false;
        RoomMember m = findMember(playerId);
        if (m != null) {
            if (m.tankType == tankType) return true;
            m.tankType = tankType;
            m.ready = false;
            broadcast(buildRoomStateMessage());
            return true;
        }
        return false;
    }

    synchronized boolean setReady(int playerId, boolean ready) {
        if (matchStarted || matchStarting) return false;
        RoomMember m = findMember(playerId);
        if (m != null) {
            if(m.ready==ready)return false;
            m.ready = ready;
            broadcast(buildRoomStateMessage());
            return true;
        }
        return false;
    }

    synchronized boolean canStart(int requestingPlayerId) {
        if (requestingPlayerId != ownerPlayerId) return false;
        if (members.size() < MIN_PLAYERS_TO_START || members.size() > MAX_PLAYERS || matchStarted || matchStarting
                || !validMap) return false;
        for (RoomMember m : members) {
            if (!m.ready) return false;
        }
        return true;
    }

    /**
     * Builds state message:
     * ROOM_STATE|<roomCode>|<arena>|<ownerId>|<count>|id,tank,ready;id,tank,ready;...
     */
    synchronized String buildRoomStateMessage() {
        StringBuilder sb = new StringBuilder("ROOM_STATE|")
                .append(roomCode).append('|')
                .append(arena.name()).append('|')
                .append(ownerPlayerId).append('|')
                .append(members.size()).append('|');

        for (int i = 0; i < members.size(); i++) {
            if (i > 0) sb.append(';');
            RoomMember m = members.get(i);
            sb.append(m.playerId).append(',')
              .append(m.tankType.name()).append(',')
              .append(m.ready ? "1" : "0");
            sb.append(',').append(m.name);
        }
        return sb.toString();
    }

    void broadcast(String message) {
        for (RoomMember m : members) {
            if (m.session != null) {
                m.session.send(message);
            }
        }
    }

    static final class RoomMember {
        final int playerId;
        final MultiplayerServer.ClientSession session;
        volatile TankType tankType;
        volatile boolean ready;
        volatile String name;
        volatile GameWorld.PlayerInput input = new GameWorld.PlayerInput(false,false,false,false,0,0,false);

        RoomMember(int playerId, MultiplayerServer.ClientSession session, TankType tankType) {
            this.playerId = playerId;
            this.session = session;
            this.tankType = tankType;
            this.name = "Player " + playerId;
        }
    }

    synchronized void setName(int playerId, String name) {
        RoomMember member = findMember(playerId);
        if (member == null || matchStarted || matchStarting) return;
        member.name = sanitizeName(name, playerId);
        broadcast(buildRoomStateMessage());
    }

    static String sanitizeName(String name, int id) {
        String clean = name == null ? "" : name.replaceAll("[^\\p{L}\\p{N} _.-]", "").trim();
        return clean.isEmpty() ? "Player " + id : clean.substring(0, Math.min(20, clean.length()));
    }
}

