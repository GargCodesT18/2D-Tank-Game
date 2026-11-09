package com.tankarena;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Bounded attacks against ephemeral loopback listeners only. No external targets or uploaded data. */
class SecurityTest {
    @Test void defaultListenerActuallyBindsOnlyToLoopback() throws Exception {
        try(ServerSocket socket=NetworkConfiguration.local(0).listen()) {
            assertTrue(socket.getInetAddress().isLoopbackAddress());assertFalse(socket.getInetAddress().isAnyLocalAddress());
        }
    }
    @Test void malformedUtf8DisconnectsWithoutCreatingARoom() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Peer peer=new Peer(server.getPort())) {
                peer.socket.getOutputStream().write(new byte[]{(byte)0xc3,0x28,0x0a});
                peer.socket.getOutputStream().flush();assertTrue(peer.awaitClosed());
                assertEquals(0,server.getRoomManager().getRoomCount());
            }
        }
    }
    @Test void javaTlsVerifiesTrustAndHostnameAndSynchronizesSixPlayers(@TempDir(factory=SixPlayerTest.WorkspaceTempDirectory.class) Path dir) throws Exception {
        Path store=dir.resolve("test-only.p12");
        String password=UUID.randomUUID().toString();
        String executableSuffix=System.getProperty("os.name").startsWith("Windows")?".exe":"";
        ProcessBuilder keytool=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","keytool"+executableSuffix).toString(),
                "-genkeypair","-alias","test","-keyalg","RSA","-keysize","2048","-validity","1","-dname","CN=localhost",
                "-ext","SAN=dns:localhost","-storetype","PKCS12","-keystore",store.toString(),"-storepass:env","TANKARENA_TEST_PASSWORD");
        keytool.environment().put("TANKARENA_TEST_PASSWORD",password);
        keytool.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process generation=keytool.start();
        try { assertTrue(generation.waitFor(30,TimeUnit.SECONDS));assertEquals(0,generation.exitValue()); }
        finally {generation.destroyForcibly();}
        ProcessBuilder probe=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java"+executableSuffix).toString(),
                "-cp",System.getProperty("java.class.path"),"com.tankarena.SecurityTlsProbe");
        probe.environment().put("TANKARENA_TLS_KEYSTORE",store.toAbsolutePath().toString());
        probe.environment().put("TANKARENA_TLS_KEYSTORE_PASSWORD",password);
        probe.environment().put("TANKARENA_TLS_TRUSTSTORE",store.toAbsolutePath().toString());
        probe.environment().put("TANKARENA_TLS_TRUSTSTORE_PASSWORD",password);
        probe.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process child=probe.start();
        try {assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(0,child.exitValue(),"TLS probe must pass trust, hostname and six-player assertions");}
        finally {child.destroyForcibly();}
    }
    @Test void safeConfigurationDefaultsAndExplicitProduction() {
        var local=NetworkConfiguration.from(new Properties(),Map.of(),false);
        assertFalse(local.production());assertEquals("127.0.0.1",local.bind());assertEquals(5050,local.port());
        assertThrows(IllegalArgumentException.class,()->NetworkConfiguration.from(new Properties(),Map.of("TANKARENA_MODE","production"),true));
        var env=Map.of("TANKARENA_MODE","production","TANKARENA_SERVER_HOST","service.example.invalid",
                "TANKARENA_SERVER_BIND","0.0.0.0","TANKARENA_SERVER_PORT","5050");
        assertTrue(NetworkConfiguration.from(new Properties(),env,true).production());
        assertFalse(NetworkConfiguration.from(new Properties(),env,true).toString().contains("service.example.invalid"));
    }
    @ParameterizedTest @ValueSource(strings={"-1","0","65536","NaN","port","5050/path"})
    void rejectsInvalidPortsWithoutReflectingValues(String value) {
        var ex=assertThrows(IllegalArgumentException.class,()->NetworkConfiguration.from(new Properties(),Map.of("TANKARENA_SERVER_PORT",value),false));
        assertEquals("Invalid network configuration",ex.getMessage());assertNull(ex.getCause());
    }
    @ParameterizedTest @ValueSource(strings={"0.0.0.0","192.0.2.7","service.example.invalid","127.0.0.1/path","localhost\n"})
    void localConstructorsCannotExposeOrContactRemoteServices(String value) {
        assertThrows(IllegalArgumentException.class,()->NetworkConfiguration.local(value,5050));
    }
    @Test void codeParsingNeverTruncatesOrGuessesAnInvite() {
        for(String code:List.of("ABC123extra","ABC-123","https://example.invalid/ABC123","ABC123?extra","/ABC123","ABC123\nREADY"))
            assertEquals("",RoomManager.extractCode(code));
        assertEquals("ABC123",RoomManager.extractCode(" tankarena://join/abc123 "));
        assertThrows(IllegalArgumentException.class,()->RoomManager.createInviteLink(""));
    }
    @Test void framingBoundsCrFloodsControlCharactersAndPartialEof() throws Exception {
        assertEquals("PING",ProtocolReader.read(new BufferedReader(new StringReader("PING\r\n")),512,100,100));
        for(String value:List.of("X".repeat(513),"\r".repeat(600),"PING\u0000\n","CREATE_ROOM"))
            assertThrows(IOException.class,()->ProtocolReader.read(new BufferedReader(new StringReader(value)),512,100,100));
    }
    @Test void tokenBucketAllowsNormalInputsAndRejectsExhaustionDeterministically() {
        CommandRateLimiter limit=new CommandRateLimiter(120,180);
        long now=System.nanoTime();for(int i=0;i<180;i++)assertTrue(limit.allow(now));
        assertFalse(limit.allow(now));assertTrue(limit.allow(now+1_000_000_000L));
    }
    @Test void socketFloodDisconnectsAndReclaimsRoom() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Peer peer=new Peer(server.getPort())) {
                peer.send("CREATE_ROOM");peer.await("ROOM_CREATED|");
                try { peer.out.print("PING\n".repeat(400));peer.out.flush(); }catch(Exception ignored) { }
                assertTrue(peer.awaitClosed());
                SixPlayerTest.await(()->server.connectionCount()==0 && server.getRoomManager().getRoomCount()==0);
            }
        }
    }
    @Test void fragmentedFrameHasDeadlineAndNoPartialCommandIsExecuted() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Peer peer=new Peer(server.getPort())) {
                peer.out.print("CREATE_ROOM");peer.out.flush();
                assertTrue(peer.awaitClosed());assertEquals(0,server.getRoomManager().getRoomCount());
            }
        }
    }
    @Test void connectionsAreBoundedAndWorkersTerminate() throws Exception {
        MultiplayerServer server=new MultiplayerServer(new NetworkConfiguration(false,"127.0.0.1","127.0.0.1",0,2));
        List<Peer> peers=new ArrayList<>();
        try {
            server.start();peers.add(new Peer(server.getPort()));peers.add(new Peer(server.getPort()));
            SixPlayerTest.await(()->server.connectionCount()==2);
            try(Peer extra=new Peer(server.getPort())){assertTrue(extra.awaitClosed());}
            assertEquals(2,server.connectionCount());
        } finally { for(Peer peer:peers)peer.close();server.close(); }
        SixPlayerTest.await(server::isTerminated);assertEquals(0,server.connectionCount());
    }
    @Test void malformedLobbyCommandsDoNotChangeMembershipOrAllowLegacyBypass() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Peer host=new Peer(server.getPort());Peer stranger=new Peer(server.getPort())) {
                host.send("CREATE_ROOM|SCOUT|URBAN_RUINS");String code=host.await("ROOM_CREATED|").split("\\|")[1];
                for(String command:List.of("HELLO|SCOUT|URBAN_RUINS","CREATE_ROOM|INVALID|URBAN_RUINS","JOIN_ROOM|"+code+"|SCOUT|extra")) {
                    stranger.send(command);assertEquals("ERROR|INVALID_COMMAND",stranger.await("ERROR|"));
                }
                assertEquals(1,server.getRoomManager().getRoomCount());assertEquals(1,server.getRoomManager().getRoom(code).getPlayerCount());
                host.send("CREATE_ROOM");assertEquals("ERROR|ALREADY_IN_ROOM",host.await("ERROR|"));
            }
        }
    }
    @Test void authorizationAndAtomicNumericValidationProtectWorldState() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Peer host=new Peer(server.getPort());Peer guest=new Peer(server.getPort())) {
                host.send("CREATE_ROOM|SCOUT|INDUSTRIAL_WARZONE");String code=host.await("ROOM_CREATED|").split("\\|")[1];
                guest.send("JOIN_ROOM|"+code+"|SCOUT");guest.await("ROOM_JOINED|");GameRoom room=server.getRoomManager().getRoom(code);
                guest.send("READY|1");assertEquals("ERROR|INVALID_COMMAND",guest.await("ERROR|"));assertFalse(room.findMember(1).ready);
                guest.send("START_MATCH");assertEquals("ERROR|CANNOT_START",guest.await("ERROR|"));assertFalse(room.isMatchStarting());
                guest.send("SELECT_ARENA|URBAN_RUINS");guest.send("READY");host.send("READY");
                SixPlayerTest.await(()->room.canStart(1));assertEquals(ArenaMap.INDUSTRIAL_WARZONE,room.getArena());
                host.send("START_MATCH");host.await("START|");guest.await("START|");
                GameWorld.PlayerInput before=room.findMember(2).input;
                for(String command:List.of("INPUT|1|false|false|false|true|100|100|true",
                        "INPUT|0|false|false|false|true|100|100|true","INPUT|7|false|false|false|true|100|100|true",
                        "INPUT|false|false|false|true|NaN|100|true","INPUT|false|false|false|true|100|Infinity|true",
                        "INPUT|false|false|false|true|bad|100|true","INPUT|false|false|false|YES|100|100|true",
                        "HEALTH|2|9999","DAMAGE|1|9999","SCORE|2|9999","TELEPORT|2|900|500")) {
                    guest.send(command);assertEquals("ERROR|INVALID_COMMAND",guest.await("ERROR|"));
                    assertSame(before,room.findMember(2).input);
                }
                guest.send("PING");guest.await("PONG");
                assertEquals(0,room.getWorld().getKills(1));assertEquals(0,room.getWorld().getPlayerShotsFired(1));
                assertEquals(TankType.SCOUT.getHealth(),room.getWorld().getTank(1).getHealth());
                assertEquals(ArenaMap.INDUSTRIAL_WARZONE.getSpawnX(1),room.getWorld().getTank(1).getX());
                guest.send("INPUT|false|false|false|true|999999|-100|true");
                SixPlayerTest.await(()->room.findMember(2).input.fire);
                assertEquals(room.getArena().getWidth(),room.findMember(2).input.aimX);assertEquals(0,room.findMember(2).input.aimY);
            }
        }
    }
    @Test void concurrentJoinsNeverExceedSixAndCleanUp() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();List<Peer> peers=new ArrayList<>();ExecutorService executor=Executors.newFixedThreadPool(8);
            try(Peer host=new Peer(server.getPort())) {
                host.send("CREATE_ROOM");String code=host.await("ROOM_CREATED|").split("\\|")[1];
                List<Future<Boolean>> results=new ArrayList<>();
                for(int i=0;i<8;i++) {
                    Peer peer=new Peer(server.getPort());peers.add(peer);
                    results.add(executor.submit(()->{peer.send("JOIN_ROOM|"+code);return peer.awaitEither("ROOM_JOINED|","REJECT|").startsWith("ROOM_JOINED|");}));
                }
                int accepted=0;for(Future<Boolean> result:results)if(result.get(8,TimeUnit.SECONDS))accepted++;
                assertEquals(5,accepted);assertEquals(6,server.getRoomManager().getRoom(code).getPlayerCount());
            } finally { peers.forEach(Peer::close);executor.shutdownNow(); }
            SixPlayerTest.await(()->server.getRoomManager().getRoomCount()==0 && server.connectionCount()==0);
        }
    }
    @Test void cooldownAndMovementDependOnServerTimeNotPacketCount() {
        GameWorld world=new GameWorld(List.of(TankType.SCOUT,TankType.SCOUT),ArenaMap.DESERT_OUTPOST);
        var control=new GameWorld.PlayerInput(false,false,false,true,1900,50,true);
        double x=world.getTank(0).getX();
        for(int i=0;i<200;i++)world.updateMultiplayer(0,List.of(control,control));
        assertEquals(x,world.getTank(0).getX());assertEquals(1,world.getPlayerShotsFired(0));
        for(int i=0;i<30;i++)world.updateMultiplayer(1.0/30,List.of(control,control));
        assertTrue(world.getPlayerShotsFired(0)<=3);assertTrue(world.getTank(0).getX()-x<=251);
    }
    @Test void oversizedServerReplyDisconnectsClient() throws Exception {
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            CompletableFuture<Void> remote=CompletableFuture.runAsync(()->{
                try(Socket socket=listener.accept()) {socket.getOutputStream().write(("X".repeat(65537)+"\n").getBytes(StandardCharsets.UTF_8));}
                catch(IOException expected) { }
            });
            try(MultiplayerClient client=new MultiplayerClient("127.0.0.1",listener.getLocalPort(),event->{})) {
                SixPlayerTest.await(()->!client.isConnected());
            }
            remote.get(6,TimeUnit.SECONDS);
        }
    }
    @Test void invalidMapAndSimulationInputAreRejectedWithoutMutation() {
        assertFalse(MapValidator.validate(600,600,List.of(),new double[][]{null,null},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(),new double[][]{{50,50},{550,550}},Double.NaN).isEmpty());
        assertFalse(MapValidator.validate(Double.POSITIVE_INFINITY,600,List.of(),new double[2][2],160).isEmpty());
        GameWorld world=new GameWorld(List.of(TankType.SCOUT,TankType.SCOUT),ArenaMap.CROSSFIRE);
        String before=world.networkSnapshot(0,false);
        for(double step:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1})
            assertThrows(IllegalArgumentException.class,()->world.updateMultiplayer(step,List.of()));
        assertThrows(IllegalArgumentException.class,()->new GameWorld.PlayerInput(false,false,false,false,Double.NaN,0,false));
        assertEquals(before,world.networkSnapshot(0,false));
    }
    @Test void preferencesAndDiagnosticsNeverEchoPrivatePaths(@TempDir(factory=SixPlayerTest.WorkspaceTempDirectory.class) Path dir) throws Exception {
        ByteArrayOutputStream output=new ByteArrayOutputStream();PrintStream original=System.err;
        try {
            System.setErr(new PrintStream(output,true,StandardCharsets.UTF_8));
            Path malformed=dir.resolve("private-settings.properties");Files.writeString(malformed,"x=\\uINVALID");new GamePreferences(malformed);
            Files.write(malformed,new byte[16_385]);new GamePreferences(malformed);
            new GamePreferences(dir).set("music",false);
            PrivacyDiagnostics.report(PrivacyDiagnostics.Event.SERVICE_START_FAILED);
        } finally {System.setErr(original);}
        String text=output.toString(StandardCharsets.UTF_8);
        assertEquals("Tank Arena: SETTINGS_READ_FAILED\nTank Arena: SETTINGS_READ_FAILED\nTank Arena: SETTINGS_READ_FAILED\nTank Arena: SETTINGS_SAVE_FAILED\nTank Arena: SERVICE_START_FAILED\n",text.replace("\r\n","\n"));
        assertFalse(text.contains(dir.toString()));
        assertEquals("The service could not accept that request.",NetworkLobbyScreen.publicError("ERROR|private endpoint and credential"));
        try(var files=Files.list(dir)){assertEquals(0,files.filter(path->path.toString().endsWith(".tmp")).count());}
    }

    static final class Peer implements AutoCloseable {
        final Socket socket;final BufferedReader in;final PrintWriter out;
        Peer(int port)throws IOException {
            socket=new Socket("127.0.0.1",port);socket.setSoTimeout(8000);
            in=new BufferedReader(new InputStreamReader(socket.getInputStream(),StandardCharsets.UTF_8));
            out=new PrintWriter(socket.getOutputStream(),true,StandardCharsets.UTF_8);
        }
        void send(String text){out.println(text);}
        String await(String prefix)throws IOException{return awaitEither(prefix,prefix);}
        String awaitEither(String first,String second)throws IOException {
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);String line;
            while(System.nanoTime()<deadline && (line=in.readLine())!=null)if(line.startsWith(first)||line.startsWith(second))return line;
            throw new AssertionError("Expected protocol response missing");
        }
        boolean awaitClosed()throws IOException {
            try { while(in.readLine()!=null){} return true; }catch(SocketException reset){return true;}
        }
        public void close(){try{socket.close();}catch(IOException ignored){}}
    }
}
