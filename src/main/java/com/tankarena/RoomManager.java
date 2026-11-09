package com.tankarena;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages active GameRoom instances on the central server,
 * room code generation, link extraction, and validation.
 */
final class RoomManager {
    static final String LINK_PREFIX = "tankarena://join/";
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<String, GameRoom> rooms = new ConcurrentHashMap<>();

    RoomManager() { }

    /** Generates a unique 6-character uppercase alphanumeric room code. */
    static String generateCode() {
        StringBuilder code = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            code.append(CODE_ALPHABET.charAt(RANDOM.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    /** Formats a room code into a canonical shareable link: tankarena://join/X7K4P2 */
    static String createInviteLink(String roomCode) {
        String clean = extractCode(roomCode);
        if(clean.isEmpty())throw new IllegalArgumentException("Invalid room code");
        return LINK_PREFIX + clean;
    }

    /**
     * Parses and cleans a room code from either a raw code (e.g. X7K4P2) or
     * a shareable invitation link (e.g. tankarena://join/X7K4P2).
     * Validates character set [A-Z0-9] and enforces max length 6.
     */
    static String extractCode(String input) {
        if (input == null) return "";
        String s = input.trim();
        if (s.toLowerCase(Locale.ROOT).startsWith(LINK_PREFIX)) {
            s = s.substring(LINK_PREFIX.length()).trim();
        }
        String cleaned = s.toUpperCase(Locale.ROOT);
        return cleaned.matches("[A-Z0-9]{6}") ? cleaned : "";
    }

    /**
     * Creates and registers a new GameRoom with a unique code.
     */
    GameRoom createRoom(ArenaMap arena) {
        while(true) {
            String code=generateCode();GameRoom room=new GameRoom(code,arena);
            if(rooms.putIfAbsent(code,room)==null)return room;
        }
    }

    /**
     * Retrieves an existing GameRoom by its room code.
     */
    GameRoom getRoom(String roomCode) {
        if (roomCode == null) return null;
        String clean = extractCode(roomCode);
        return rooms.get(clean);
    }

    GameRoom createRoomWithCode(String code,ArenaMap arena) {
        if(code==null || !code.matches("[A-Z0-9]{6}"))throw new IllegalArgumentException("Invalid room code");
        GameRoom room=new GameRoom(code,arena);
        if(rooms.putIfAbsent(code,room)!=null)throw new IllegalArgumentException("Room code already exists");
        return room;
    }

    /**
     * Removes a room when empty or match ends.
     */
    void removeRoom(String roomCode) {
        if (roomCode != null) {
            rooms.remove(extractCode(roomCode));
        }
    }

    /** Returns all active rooms. */
    List<GameRoom> getAllRooms() {
        return new ArrayList<>(rooms.values());
    }

    int getRoomCount() {
        return rooms.size();
    }
}
