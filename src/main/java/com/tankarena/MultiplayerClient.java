package com.tankarena;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * Client connection to the central Tank Arena server.
 * Supports room creation, room joining, tank selection, ready toggling,
 * match starting (for room owner), leaving, and game input streaming.
 */
final class MultiplayerClient implements Closeable {
    private final Socket socket;
    private final PrintWriter out;
    private final Thread receiver;
    private volatile Consumer<String> messageListener;
    private final java.util.concurrent.atomic.AtomicReference<String> latestSnapshot = new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.BlockingQueue<String> outbound = new java.util.concurrent.ArrayBlockingQueue<>(128);
    private final Thread sender;
    private volatile boolean connected = true;

    MultiplayerClient(String host, int port, Consumer<String> messages) throws IOException {
        this(NetworkConfiguration.local(host,port),messages);
    }

    MultiplayerClient(NetworkConfiguration configuration, Consumer<String> messages) throws IOException {
        this.messageListener = messages;
        this.socket = configuration.connect();
        this.socket.setTcpNoDelay(true);
        this.socket.setSoTimeout(1000);
        this.out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)));
        this.receiver = new Thread(() -> {
            try {
                String line;
                while (connected && (line = ProtocolReader.read(in,65536,45_000,5000)) != null) {
                    if (line.startsWith("STATE|")) latestSnapshot.set(line);
                    else if(!line.equals("PONG")) { Consumer<String> listener = messageListener; if (listener != null) listener.accept(line); }
                }
            } catch (IOException ignored) {
            } finally {
                connected = false;
                try { socket.close(); } catch (IOException ignored) { }
                if (messageListener != null) {
                    messageListener.accept("DISCONNECTED");
                }
            }
        }, "tank-arena-client-receiver");
        this.receiver.setDaemon(true);
        this.sender = new Thread(() -> {
            try {
                long heartbeat=System.nanoTime();
                while (connected) {
                    String next = outbound.poll(100, java.util.concurrent.TimeUnit.MILLISECONDS);
                    if(System.nanoTime()-heartbeat>5_000_000_000L){out.println("PING");heartbeat=System.nanoTime();if(out.checkError()){close();return;}}
                    if (next != null) { out.println(next); if (out.checkError()) { close(); return; } }
                }
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }, "tank-arena-client-sender");
        this.sender.setDaemon(true);
        this.sender.start();
        this.receiver.start();
    }

    /** Backward compatibility constructor for tests or quick-joins */
    MultiplayerClient(String host, int port, TankType tankType, ArenaMap arena,
                      Consumer<String> messages) throws IOException {
        this(host, port, messages);
        createRoom(tankType, arena);
    }

    synchronized void send(String message) {
        if (connected && !outbound.offer(message)) close();
    }
    boolean isConnected() { return connected && !socket.isClosed(); }
    boolean isSecure() { return socket instanceof javax.net.ssl.SSLSocket; }
    String consumeSnapshot() { return latestSnapshot.getAndSet(null); }
    void setName(String name) { send("SET_NAME|" + GameRoom.sanitizeName(name, 1)); }

    void setListener(Consumer<String> listener) {
        this.messageListener = listener;
    }

    void createRoom(TankType tankType, ArenaMap arena) {
        send("CREATE_ROOM|" + (tankType != null ? tankType.name() : "ASSAULT")
                + "|" + (arena != null ? arena.name() : "TRAINING_GROUNDS"));
    }

    void joinRoom(String roomCode, TankType tankType) {
        send("JOIN_ROOM|" + RoomManager.extractCode(roomCode)
                + "|" + (tankType != null ? tankType.name() : "ASSAULT"));
    }

    void selectTank(TankType tankType) {
        if (tankType != null) {
            send("SELECT_TANK|" + tankType.name());
        }
    }

    void selectArena(ArenaMap arena) {
        if (arena != null) {
            send("SELECT_ARENA|" + arena.name());
        }
    }

    void setReady(boolean ready) {
        send(ready ? "READY" : "UNREADY");
    }

    void ready() {
        setReady(true);
    }

    void startMatch() {
        send("START_MATCH");
    }

    void leaveRoom() {
        send("LEAVE_ROOM");
    }

    void sendInput(boolean up, boolean down, boolean left, boolean right,
                   double aimX, double aimY, boolean fire) {
        send("INPUT|" + up + '|' + down + '|' + left + '|' + right + '|'
                + aimX + '|' + aimY + '|' + fire);
    }

    @Override
    public void close() {
        connected = false;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        receiver.interrupt();
        sender.interrupt();
    }
}
