package com.tankarena;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Authoritative central Tank Arena server.
 * Manages TCP sockets, routes incoming connections to rooms via RoomManager,
 * enforces room ownership and security validations, and runs the 30 Hz tick simulation.
 */
final class MultiplayerServer implements AutoCloseable {
    static final int DEFAULT_PORT = 5050;
    private final int port;
    private final NetworkConfiguration configuration;
    private final RoomManager roomManager;
    private final ExecutorService workers;
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final List<ClientSession> sessions = new ArrayList<>();
    private volatile ServerSocket serverSocket;
    private final String initialRoomCode;

    MultiplayerServer(int port) {
        this(port, null, null, null);
    }

    MultiplayerServer(NetworkConfiguration configuration) {
        this(configuration,null,null);
    }

    MultiplayerServer(int port, TankType hostTank, ArenaMap arena) {
        this(port, hostTank, arena, null);
    }

    MultiplayerServer(int port, TankType hostTank, ArenaMap arena, String roomCode) {
        this(NetworkConfiguration.local(port),arena,roomCode);
    }

    private MultiplayerServer(NetworkConfiguration configuration,ArenaMap arena,String roomCode) {
        this.configuration=configuration;
        this.port = configuration.port();
        int threads=configuration.maxConnections()*3+2;
        this.workers=new java.util.concurrent.ThreadPoolExecutor(threads,threads,0,
                java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(threads*2),r->{
                    Thread thread=new Thread(r,"tank-arena-server-worker");thread.setDaemon(true);return thread;
                });
        this.roomManager = new RoomManager();
        this.initialRoomCode = (roomCode != null && !roomCode.isEmpty()) ? roomCode : null;
        if (arena != null) {
            if(initialRoomCode!=null)roomManager.createRoomWithCode(initialRoomCode,arena);
            else roomManager.createRoom(arena);
        }
    }

    RoomManager getRoomManager() {
        return roomManager;
    }

    String getRoomCode() {
        List<GameRoom> rooms = roomManager.getAllRooms();
        if (!rooms.isEmpty()) {
            return rooms.get(0).getRoomCode();
        }
        return initialRoomCode != null ? initialRoomCode : "";
    }

    synchronized void start() throws IOException {
        if(!running.get() || serverSocket!=null)throw new IllegalStateException("Server cannot be started twice");
        ServerSocket server = configuration.listen();
        serverSocket = server;
        workers.execute(() -> acceptLoop(server));
    }
    int getPort() { return serverSocket == null ? port : serverSocket.getLocalPort(); }

    private void acceptLoop(ServerSocket server) {
        try (server) {
            while (running.get()) {
                Socket socket = server.accept();
                try {
                    socket.setTcpNoDelay(true);
                    socket.setSoTimeout(1000);
                } catch(IOException disconnected) {
                    try {socket.close();}catch(IOException ignored) { }
                    continue; // Failure to configure one accepted socket must not stop admission.
                }
                ClientSession session = new ClientSession(socket);
                synchronized (sessions) {
                    if (!running.get() || sessions.size()>=configuration.maxConnections()) {
                        socket.close();
                        continue;
                    }
                    sessions.add(session);
                }
                try { workers.execute(session); }
                catch(java.util.concurrent.RejectedExecutionException shuttingDown) { session.close();removeSession(session); }
            }
        } catch (IOException e) {
            // server closed
        }
    }

    int connectionCount() { synchronized(sessions) { return sessions.size(); } }
    boolean isTerminated() { return workers.isTerminated(); }

    private void removeSession(ClientSession session) {
        synchronized (sessions) {
            sessions.remove(session);
        }
    }

    @Override
    public synchronized void close() {
        running.set(false);
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        synchronized (sessions) {
            for (ClientSession s : sessions) {
                s.close();
            }
            sessions.clear();
        }
        workers.shutdownNow();
    }

    private void runRoomTickLoop(GameRoom room) {
        final long step = 1_000_000_000L / 30;
        long deadline = System.nanoTime();
        while (running.get() && room.isMatchStarted()) {
            long now = System.nanoTime();
            double dt = 1.0 / 30;
            GameWorld current = room.getWorld();
            if (current != null) {
                List<GameWorld.PlayerInput> inputs = new ArrayList<>(GameRoom.MAX_PLAYERS);
                List<GameRoom.RoomMember> members = room.getMembers();
                for (int slot = 0; slot < GameRoom.MAX_PLAYERS; slot++) {
                    int playerId = slot + 1;
                    GameRoom.RoomMember m = null;
                    for (GameRoom.RoomMember mem : members) {
                        if (mem.playerId == playerId) {
                            m = mem;
                            break;
                        }
                    }
                    if (m != null) {
                        inputs.add(m.input);
                    } else {
                        current.killPlayer(slot);
                        inputs.add(new GameWorld.PlayerInput(false, false, false, false, 0, 0, false));
                    }
                }

                current.updateMultiplayer(dt, inputs);
                room.addElapsed(dt);

                int aliveCount = current.getAliveCount();
                int winnerId = current.getWinnerPlayerId();
                boolean over = (aliveCount <= 1);

                String state = current.networkSnapshot(room.getElapsed(), over);
                room.broadcast(state);

                if (over) {
                    room.broadcast("GAME_OVER|" + winnerId);
                    room.setMatchStarted(false);
                    break;
                }
            }
            deadline += step;
            if (System.nanoTime() - deadline > step * 3) deadline = System.nanoTime();
            long wait = deadline - System.nanoTime();
            if (wait > 0) {
                try {
                    Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private static double clamp(double n, double low, double high) {
        return Math.max(low, Math.min(high, n));
    }

    /**
     * Session handler per TCP socket connection.
     */
    final class ClientSession implements Runnable {
        private final Socket socket;
        private PrintWriter out;
        private volatile GameRoom currentRoom;
        private volatile int assignedPlayerId = -1;
        private final java.util.concurrent.BlockingQueue<String> outbound = new java.util.concurrent.ArrayBlockingQueue<>(128);
        private volatile boolean closed;
        private final CommandRateLimiter commands=new CommandRateLimiter(120,180);
        private final CommandRateLimiter lobbyCommands=new CommandRateLimiter(4,16);

        ClientSession(Socket socket) {
            this.socket = socket;
        }

        int getAssignedPlayerId() {
            return assignedPlayerId;
        }

        GameRoom getCurrentRoom() {
            return currentRoom;
        }

        @Override
        public void run() {
            try (socket;
                 BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8.newDecoder()
                         .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)))) {
                if(socket instanceof javax.net.ssl.SSLSocket tls) {
                    socket.setSoTimeout(5000);tls.startHandshake();socket.setSoTimeout(1000);
                }
                out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
                workers.execute(() -> {
                    try {
                        while (!closed && running.get()) {
                            String next = outbound.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                            if (next != null) { out.println(next); if (out.checkError()) { close(); return; } }
                        }
                    } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                });
                String line;
                while (running.get() && !closed && (line = ProtocolReader.read(in,512,30_000,5000)) != null) {
                    if(!commands.allow() || (!line.startsWith("INPUT|") && !line.equals("PING") && !lobbyCommands.allow())) {
                        close();break;
                    }
                    handle(line);
                }
            } catch (IOException | java.util.concurrent.RejectedExecutionException ignored) {
            } finally {
                leaveCurrentRoom();
                close();
                removeSession(this);
            }
        }

        private void handle(String line) {
            try {
                if ("PING".equals(line)) {
                    send("PONG");
                } else if (line.equals("CREATE_ROOM") || line.startsWith("CREATE_ROOM|")) {
                    handleCreateRoom(line);
                } else if (line.startsWith("JOIN_ROOM|")) {
                    handleJoinRoom(line);
                } else if (line.startsWith("SELECT_TANK|")) {
                    handleSelectTank(line);
                } else if (line.startsWith("SELECT_ARENA|")) {
                    handleSelectArena(line);
                } else if (line.startsWith("SET_NAME|")) {
                    if (currentRoom != null) currentRoom.setName(assignedPlayerId, line.substring(9));
                } else if ("READY".equals(line)) {
                    handleReady(true);
                } else if ("UNREADY".equals(line)) {
                    handleReady(false);
                } else if ("START_MATCH".equals(line)) {
                    handleStartMatch();
                } else if ("LEAVE_ROOM".equals(line)) {
                    leaveCurrentRoom();
                    send("LEFT_ROOM");
                } else if (line.startsWith("INPUT|")) {
                    handleInput(line);
                } else send("ERROR|INVALID_COMMAND");
            } catch (IllegalArgumentException invalid) {
                send("ERROR|INVALID_COMMAND");
            }
        }

        private void handleCreateRoom(String line) {
            String[] parts = line.split("\\|",-1);
            if(parts.length>3)throw new IllegalArgumentException();
            TankType tankType = (parts.length > 1) ? parseTank(parts[1]) : TankType.ASSAULT;
            ArenaMap arena = (parts.length > 2) ? parseArena(parts[2]) : ArenaMap.TRAINING_GROUNDS;
            if(currentRoom!=null) { send("ERROR|ALREADY_IN_ROOM");return; }

            GameRoom room = roomManager.createRoom(arena);
            int id = room.addMember(this, tankType);
            if (id > 0) {
                currentRoom = room;
                assignedPlayerId = id;
                send("ROOM_CREATED|" + room.getRoomCode() + "|" + id);
                send("WELCOME|" + id);
                send(room.buildRoomStateMessage());
            } else {
                send("ERROR|ROOM_CREATE_FAILED");
            }
        }

        private void handleJoinRoom(String line) {
            String[] parts = line.split("\\|",-1);
            if(parts.length>3)throw new IllegalArgumentException();
            if (parts.length < 2) {
                send("ERROR|MISSING_ROOM_CODE");
                return;
            }
            String code = RoomManager.extractCode(parts[1]);
            TankType tankType = (parts.length > 2) ? parseTank(parts[2]) : TankType.ASSAULT;
            if(currentRoom!=null) { send("ERROR|ALREADY_IN_ROOM");return; }
            GameRoom room = roomManager.getRoom(code);
            if (room == null) {
                send("REJECT|INVALID_ROOM");
                return;
            }
            if (room.isMatchStarted() || room.isMatchStarting()) {
                send("REJECT|MATCH_IN_PROGRESS");
                return;
            }
            if (room.getPlayerCount() >= GameRoom.MAX_PLAYERS) {
                send("REJECT|FULL");
                return;
            }

            joinSpecificRoom(room, tankType);
        }

        private void joinSpecificRoom(GameRoom room, TankType tankType) {
            synchronized(room) {
            if(roomManager.getRoom(room.getRoomCode())!=room){send("REJECT|INVALID_ROOM");return;}
            int id = room.addMember(this, tankType);
            if (id > 0) {
                currentRoom = room;
                assignedPlayerId = id;
                send("ROOM_JOINED|" + room.getRoomCode() + "|" + id);
                send("WELCOME|" + id);
                send(room.buildRoomStateMessage());
                send("LOBBY|" + (room.getPlayerCount() >= 2 ? "READY" : "WAITING"));
                room.broadcast("PLAYER_CONNECTED|" + id + "|" + tankType.name());
                if (room.getPlayerCount() >= 2) {
                    room.broadcast("OPPONENT_CONNECTED");
                }
            } else {
                send("REJECT|FULL");
            }
            }
        }

        private void handleSelectTank(String line) {
            if (currentRoom == null) return;
            String[] parts = line.split("\\|",-1);
            if(parts.length!=2)throw new IllegalArgumentException();
            if (parts.length > 1) {
                TankType tank = parseTank(parts[1]);
                if (tank != null) {
                    currentRoom.updateTank(assignedPlayerId, tank);
                }
            }
        }

        private void handleSelectArena(String line) {
            if (currentRoom == null) return;
            String[] parts = line.split("\\|",-1);
            if(parts.length!=2)throw new IllegalArgumentException();
            if (parts.length > 1) {
                ArenaMap arena = parseArena(parts[1]);
                if (arena != null) {
                    currentRoom.setArena(assignedPlayerId, arena);
                }
            }
        }

        private void handleReady(boolean ready) {
            if (currentRoom == null) return;
            boolean changed = currentRoom.setReady(assignedPlayerId, ready);
            if (ready && changed) {
                currentRoom.broadcast("PLAYER_READY|" + assignedPlayerId);
            }
        }

        private void handleStartMatch() {
            GameRoom room = currentRoom;
            if (room == null) return;
            synchronized (room) {
                if (room.canStart(assignedPlayerId)) {
                    room.setMatchStarting(true);
                    long generation=room.getCountdownGeneration();
                    workers.execute(() -> countdownAndStart(room,generation));
                } else send("ERROR|CANNOT_START");
            }
        }

        private void countdownAndStart(GameRoom room,long generation) {
            for (int count = 3; count >= 1; count--) {
                if (!running.get() || !room.isCountdownCurrent(generation) || room.getPlayerCount() < GameRoom.MIN_PLAYERS_TO_START) {
                    return;
                }
                room.broadcast("COUNTDOWN|" + count);
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    synchronized(room){if(room.isCountdownCurrent(generation))room.setMatchStarting(false);}
                    return;
                }
            }
            if (!running.get() || !room.isCountdownCurrent(generation) || room.getPlayerCount() < GameRoom.MIN_PLAYERS_TO_START) {
                return;
            }
            room.broadcast("COUNTDOWN|FIGHT!");
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                synchronized(room){if(room.isCountdownCurrent(generation))room.setMatchStarting(false);}
                return;
            }

            synchronized (room) {
                if (!running.get() || !room.isCountdownCurrent(generation) || room.getPlayerCount() < GameRoom.MIN_PLAYERS_TO_START) {
                    return;
                }

                List<GameRoom.RoomMember> members = room.getMembers();
                List<TankType> types = new ArrayList<>();
                StringBuilder startMsg = new StringBuilder("START|").append(room.getArena().name());
                for (int slot = 0; slot < GameRoom.MAX_PLAYERS; slot++) {
                    int pId = slot + 1;
                    GameRoom.RoomMember m = null;
                    for (GameRoom.RoomMember member : members) {
                        if (member.playerId == pId) {
                            m = member;
                            break;
                        }
                    }
                    if (m != null && m.tankType != null) {
                        types.add(m.tankType);
                        startMsg.append('|').append(m.tankType.name());
                    } else {
                        types.add(null);
                        startMsg.append("|NONE");
                    }
                }
                room.setWorld(new GameWorld(types, room.getArena()));
                room.resetElapsed();
                room.setMatchStarted(true);
                room.setMatchStarting(false);
                room.broadcast(startMsg.toString());
                workers.execute(() -> runRoomTickLoop(room));
            }
        }

        private void handleInput(String line) {
            if (currentRoom == null || !currentRoom.isMatchStarted()) return;
            GameRoom.RoomMember member = currentRoom.findMember(assignedPlayerId);
            if (member == null) return;

            String[] p = line.split("\\|",-1);
            int offset = (p.length == 9) ? 1 : 0;
            if(p.length!=8 && p.length!=9)throw new IllegalArgumentException();
            if (p.length == 8 || p.length == 9) {
                if (offset == 1) {
                    int sentId = Integer.parseInt(p[1]);
                    if (sentId < 1 || sentId>GameRoom.MAX_PLAYERS || sentId != assignedPlayerId) throw new IllegalArgumentException();
                }
                boolean up = strictBoolean(p[offset+1]),down=strictBoolean(p[offset+2]);
                boolean left=strictBoolean(p[offset+3]),right=strictBoolean(p[offset+4]);
                boolean fire=strictBoolean(p[offset+7]);
                double x = Double.parseDouble(p[offset + 5]);
                double y = Double.parseDouble(p[offset + 6]);
                if(!Double.isFinite(x) || !Double.isFinite(y))throw new IllegalArgumentException();
                x=clamp(x,0,currentRoom.getArena().getWidth());y=clamp(y,0,currentRoom.getArena().getHeight());
                member.input=new GameWorld.PlayerInput(up,down,left,right,x,y,fire);
            }
        }

        private void leaveCurrentRoom() {
            GameRoom r = currentRoom;
            if (r != null) {
                int pid = assignedPlayerId;
                currentRoom = null;
                assignedPlayerId = -1;
                synchronized(r) {
                r.removeMember(pid);
                if (r.getPlayerCount() == 0) {
                    roomManager.removeRoom(r.getRoomCode());
                }
                }
            }
        }

        void send(String line) {
            if (!closed && !outbound.offer(line)) close();
        }

        void close() {
            closed = true;
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        private TankType parseTank(String str) {
            return TankType.valueOf(str);
        }

        private ArenaMap parseArena(String str) {
            return ArenaMap.valueOf(str);
        }
    }

    private static boolean strictBoolean(String value) {
        if(!value.equals("true") && !value.equals("false"))throw new IllegalArgumentException();
        return value.equals("true");
    }

}
