package com.tankarena;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import static org.junit.jupiter.api.Assertions.*;

class SixPlayerTest {
    @Test void presetRoomCodesAreRegisteredAndRestartIsRejected() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0,TankType.SCOUT,ArenaMap.INDUSTRIAL_WARZONE,"ABCD23")) {
            assertNotNull(server.getRoomManager().getRoom("ABCD23"));server.start();assertThrows(IllegalStateException.class,server::start);
        }
    }
    @Test void malformedSnapshotsNeverPartiallyMutateTheWorld() {
        GameWorld world=new GameWorld(Collections.nCopies(6,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        String original=world.networkSnapshot(0,false);String[] fields=original.split("\\|",-1);
        fields[1]="999";fields[2]="100,100,0,0,1,0,0,0,0,0";fields[15]="broken";
        world.applyNetworkSnapshot(String.join("|",fields));assertEquals(original,world.networkSnapshot(0,false));assertEquals(0,world.getNetworkElapsed());
        fields=original.split("\\|",-1);fields[2]="NaN,100,0,0,70,0,0,0,0,0";
        world.applyNetworkSnapshot(String.join("|",fields));assertEquals(original,world.networkSnapshot(0,false));
    }
    @Test void sweptBulletsHitThinCoverAndRespectTankGeometry() {
        Tank owner=new Tank(10,100,TankType.SCOUT,PlayerPalette.color(0),false);
        Tank target=new Tank(100,100,TankType.SCOUT,PlayerPalette.color(1),true);
        assertFalse(new Bullet(owner,62,100,0,20).hits(target),"A shell 38 units from the tank center must not hit");
        assertTrue(new Bullet(owner,74,100,0,20).hits(target));
        Bullet fast=new Bullet(owner,50,100,0,20,2000);fast.update(0.05);
        Wall thin=new Wall(130,70,2,60);
        assertTrue(fast.hits(thin),"The swept segment must hit thin cover even if the endpoint passes it");
        assertTrue(fast.hitFraction(target)<fast.hitFraction(thin),"The nearer target wins collision ordering");
        assertFalse(new Bullet(owner,100,125,0,20).hits(target));
    }
    public static final class WorkspaceTempDirectory implements org.junit.jupiter.api.io.TempDirFactory {
        public java.nio.file.Path createTempDirectory(org.junit.jupiter.api.extension.AnnotatedElementContext element,
                org.junit.jupiter.api.extension.ExtensionContext context) throws java.io.IOException {
            return java.nio.file.Files.createTempDirectory(java.nio.file.Path.of("target").toAbsolutePath(),"preferences-test-");
        }
    }
    @Test void preferencesPersistAndClampCorruptValues(@org.junit.jupiter.api.io.TempDir(factory=WorkspaceTempDirectory.class) java.nio.file.Path dir) throws Exception {
        java.nio.file.Path file=dir.resolve("settings.properties");GamePreferences settings=new GamePreferences(file);
        settings.set("music",false);settings.set("masterVolume",0.35);settings.set("reducedMotion",true);
        GamePreferences loaded=new GamePreferences(file);assertFalse(loaded.flag("music",true));assertTrue(loaded.flag("reducedMotion",false));assertEquals(0.35,loaded.volume("masterVolume"));
        java.nio.file.Files.writeString(file,"masterVolume=NaN\nmusicVolume=8\neffectsVolume=-1\n");
        loaded=new GamePreferences(file);assertEquals(0.7,loaded.volume("masterVolume"));assertEquals(1,loaded.volume("musicVolume"));assertEquals(0,loaded.volume("effectsVolume"));
    }
    @Test void destroyedWallsKeepSnapshotIdentity() {
        GameWorld w=new GameWorld(List.of(TankType.SNIPER,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        w.getTank(0).moveTo(900,200);
        List<GameWorld.PlayerInput> controls=Arrays.asList(new GameWorld.PlayerInput(false,false,false,false,900,400,true),null);
        for(int i=0;i<200;i++)w.updateMultiplayer(1.0/30,controls);
        assertTrue(w.getWallsDestroyed()>0);
        GameWorld copy=new GameWorld(List.of(TankType.SNIPER,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        copy.applyNetworkSnapshot(w.networkSnapshot(7,false));assertEquals(w.getRemainingWallCount(),copy.getRemainingWallCount());
        assertEquals(w.getWallsDestroyed(),copy.getWallsDestroyed());
        assertEquals(w.getWallsDestroyed(),copy.getPlayerWallsDestroyed(0));
        assertEquals(w.networkSnapshot(7,false),copy.networkSnapshot(7,false));
    }
    @Test void legacyProtocolAndSinglePlayerRegression() throws Exception { MultiplayerSmokeCheck.main(new String[0]); }
    @Test void allMapsHaveSixSafeConnectedSpawns() {
        for(ArenaMap map:ArenaMap.values()) assertEquals(List.of(),MapValidator.validate(map),map.name());
    }
    @Test void rejectsInvalidGeometryAndTrappedSpawns() {
        assertFalse(MapValidator.validate(100,100,List.of(),new double[][]{{50,50}},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(new Wall(580,0,50,50)),new double[][]{{100,100}},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(),new double[][]{{5,5}},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(),new double[][]{{100,100},{120,100}},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(new Wall(180,0,50,600)),new double[][]{{100,100},{450,450}},160).isEmpty());
        assertFalse(MapValidator.validate(600,600,List.of(new Wall(80,80,50,50)),new double[][]{{100,100}},160).isEmpty());
        assertThrows(IllegalArgumentException.class,()->ArenaMap.INDUSTRIAL_WARZONE.getSpawnX(6));
        assertThrows(IllegalArgumentException.class,()->new GameWorld(Collections.nCopies(7,TankType.SCOUT),ArenaMap.CROSSFIRE));
    }
    @ParameterizedTest @ValueSource(ints={2,3,4,5,6})
    void movementCombatStatisticsAndSnapshots(int count) {
        GameWorld world=new GameWorld(Collections.nCopies(count,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE,new Random(5));
        GameWorld copy=new GameWorld(Collections.nCopies(count,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE,new Random(6));
        List<GameWorld.PlayerInput> idle=inputs(count,false,false,0,0);
        for(int i=0;i<50;i++)world.updateMultiplayer(1.0/30,idle);
        // Every slot must move independently and clamp against the large-map boundaries.
        for(int i=0;i<count;i++) {
            Tank tank=world.getTank(i);tank.moveTo(100,100+i*65);
        }
        for(int i=0;i<30;i++)world.updateMultiplayer(1.0/30,inputs(count,true,false,1900,0));
        for(int i=0;i<count;i++)assertTrue(world.getTank(i).getX()>250,"slot "+i+" moves");
        // Put the shooter and target in an unobstructed lane; test each player's authoritative kill credit.
        for(int shooter=0;shooter<count;shooter++) {
            GameWorld duel=new GameWorld(Collections.nCopies(count,TankType.SNIPER),ArenaMap.INDUSTRIAL_WARZONE,new Random(5));
            for(int step=0;step<50;step++)duel.updateMultiplayer(1.0/30,idle);
            int target=(shooter+1)%count;
            duel.getTank(shooter).moveTo(80,80);duel.getTank(target).moveTo(240,80);
            List<GameWorld.PlayerInput> controls=new ArrayList<>(idle);
            controls.set(shooter,new GameWorld.PlayerInput(false,false,false,false,240,80,true));
            for(int step=0;step<70;step++)duel.updateMultiplayer(1.0/30,controls);
            assertFalse(duel.getTank(target).isAlive(),"target eliminated by slot "+shooter);
            assertEquals(1,duel.getKills(shooter));assertEquals(75,duel.getPlayerDamageDealt(shooter),0.001);
            GameWorld replica=new GameWorld(Collections.nCopies(count,TankType.SNIPER),ArenaMap.INDUSTRIAL_WARZONE);
            replica.applyNetworkSnapshot(duel.networkSnapshot(2.4,false));
            assertEquals(duel.getPlayerShotsFired(shooter),replica.getPlayerShotsFired(shooter));
            assertEquals(duel.getPlayerShotsHit(shooter),replica.getPlayerShotsHit(shooter));
            assertEquals(75,replica.getPlayerDamageReceived(target),0.001);assertEquals(1,replica.getKills(shooter));
            assertFalse(replica.getTank(target).isAlive());
        }
        copy.applyNetworkSnapshot(world.networkSnapshot(4,false));
        assertEquals(count,copy.getAliveCount());assertEquals(4,copy.getNetworkElapsed());
        for(int i=0;i<count;i++)assertEquals(world.getTank(i).getX(),copy.getTank(i).getX());
        for(int i=0;i<count-1;i++)world.killPlayer(i);
        assertEquals(count,world.getWinnerPlayerId());
        world.killPlayer(count-1);assertEquals(0,world.getWinnerPlayerId());
    }
    @Test void protectionAndCollisionDoNotChangeSinglePlayerRules() {
        GameWorld w=new GameWorld(List.of(TankType.SNIPER,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        w.getTank(0).moveTo(80,80);w.getTank(1).moveTo(200,80);
        for(int i=0;i<20;i++)w.updateMultiplayer(1.0/30,Arrays.asList(new GameWorld.PlayerInput(false,false,false,false,200,80,true),null));
        assertEquals(70,w.getTank(1).getHealth());
        Wall barrier=ArenaMap.INDUSTRIAL_WARZONE.createWalls().get(0);
        w.getTank(0).moveTo(barrier.getX()-45,barrier.getY()+barrier.getHeight()/2);
        for(int i=0;i<100;i++)w.updateMultiplayer(1.0/30,Arrays.asList(new GameWorld.PlayerInput(false,false,false,true,0,0,false),null));
        assertTrue(w.getTank(0).getX()<=barrier.getX()-Tank.WIDTH/2);
        w.getTank(0).moveTo(w.getWidth()-80,w.getHeight()-90);
        for(int i=0;i<100;i++)w.updateMultiplayer(1.0/30,Arrays.asList(new GameWorld.PlayerInput(false,true,false,true,0,0,false),null));
        assertTrue(w.getTank(0).getX()<=w.getWidth()-Tank.WIDTH/2-4);assertTrue(w.getTank(0).getY()<=w.getHeight()-Tank.HEIGHT/2-4);
        assertTrue(w.getTank(0).getX()>1000,"large-map movement isn't clamped at legacy boundary");
        GameplaySmokeCheck.main(new String[0]);
    }
    @Test void cameraRoundTripsAndClampsAtEveryResolution() {
        for(int[] size:new int[][]{{900,600},{1280,800},{1920,1080}}) {
            BattleCamera c=new BattleCamera();c.update(size[0],size[1],1800,1200,1600,1100,1);
            assertEquals(800,c.getX());assertEquals(580,c.getY());
            assertEquals(1500,c.worldX(c.screenX(1500)),0.00001);assertEquals(850,c.worldY(c.screenY(850)),0.00001);
            double old=c.getX();c.update(size[0],size[1],1800,1200,100,100,1.0/60);
            assertTrue(c.getX()>0 && c.getX()<old,"smooth follow");
        }
    }
    @ParameterizedTest @ValueSource(ints={2,3,4,5,6})
    void tcpLifecycleAndSynchronization(int count) throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();List<Client> clients=new ArrayList<>();String code;
            try {
                Client host=new Client(server.getPort());clients.add(host);host.client.createRoom(TankType.ASSAULT,ArenaMap.INDUSTRIAL_WARZONE);
                code=host.await("ROOM_CREATED|").split("\\|")[1];
                for(int i=1;i<count;i++) {
                    Client guest=new Client(server.getPort());clients.add(guest);guest.client.joinRoom(code,TankType.values()[i%4]);
                    assertTrue(guest.await("ROOM_JOINED|").endsWith("|"+(i+1)));
                    guest.client.setName("Pilot "+(i+1));
                }
                GameRoom room=server.getRoomManager().getRoom(code);assertEquals(count,room.getPlayerCount());
                if(count==6)try(Client extra=new Client(server.getPort())){extra.client.joinRoom(code,TankType.SCOUT);assertEquals("REJECT|FULL",extra.await("REJECT|"));}
                if(count>1) {
                    clients.get(1).client.selectArena(ArenaMap.URBAN_RUINS);
                    clients.get(1).client.startMatch();assertEquals("ERROR|CANNOT_START",clients.get(1).await("ERROR|"));
                    assertEquals(ArenaMap.INDUSTRIAL_WARZONE,room.getArena());
                }
                host.client.selectArena(ArenaMap.DESERT_OUTPOST);
                await(()->room.getArena()==ArenaMap.DESERT_OUTPOST);
                for(Client c:clients)c.client.ready();await(()->room.getMembers().stream().allMatch(m->m.ready));
                host.client.startMatch();String start=host.await("START|");assertTrue(start.startsWith("START|DESERT_OUTPOST|"));
                for(int i=1;i<count;i++)assertEquals(start,clients.get(i).await("START|"));
                for(Client c:clients)assertNotNull(c.snapshot());
                // Spoofed slot IDs and invalid coordinates may not take control of another player.
                clients.get(count-1).client.send("INPUT|1|false|false|false|true|NaN|Infinity|true");
                Client last=clients.get(count-1);int id=count;
                last.client.sendInput(false,false,true,false,99999,99999,true);
                await(()->room.findMember(id).input.aimX==ArenaMap.DESERT_OUTPOST.getWidth() && room.findMember(id).input.aimY==ArenaMap.DESERT_OUTPOST.getHeight());
                GameWorld replica=new GameWorld(Collections.nCopies(count,TankType.ASSAULT),ArenaMap.DESERT_OUTPOST);
                await(()->{String state=last.client.consumeSnapshot();if(state!=null)replica.applyNetworkSnapshot(state);return replica.getPlayerShotsFired(id-1)>0;});
                assertEquals(count,replica.getAliveCount());
                // Host departure migrates identity without ending a 3+ player match.
                host.close();await(()->room.getOwnerPlayerId()==2);
                if(count>2) {assertTrue(room.isMatchStarted());assertNotNull(last.snapshot());}
                for(int i=1;i<count-1;i++)clients.get(i).close();
                assertEquals("GAME_OVER|"+count,last.await("GAME_OVER|"));
                last.close();await(()->server.getRoomManager().getRoom(code)==null);
                assertEquals(0,server.getRoomManager().getRoomCount());
            }finally{for(Client c:clients)c.close();}
        }
    }
    @Test void holesMigrationCapacityAndCountdownCancellation() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Client a=new Client(server.getPort());Client b=new Client(server.getPort());Client c=new Client(server.getPort())) {
                a.client.createRoom(TankType.ASSAULT,ArenaMap.URBAN_RUINS);String code=a.await("ROOM_CREATED|").split("\\|")[1];
                b.client.joinRoom(code,TankType.SCOUT);b.await("ROOM_JOINED|");c.client.joinRoom(code,TankType.SNIPER);c.await("ROOM_JOINED|");
                GameRoom room=server.getRoomManager().getRoom(code);a.close();await(()->room.getOwnerPlayerId()==2);
                b.client.ready();c.client.ready();await(()->room.canStart(2));b.client.startMatch();b.await("COUNTDOWN|");
                c.client.leaveRoom();c.await("LEFT_ROOM");await(()->!room.isMatchStarting());
                c.client.joinRoom(code,TankType.SNIPER);assertTrue(c.await("ROOM_JOINED|").endsWith("|1"));
                c.client.ready();await(()->room.canStart(2));b.client.startMatch();String message=b.await("START|");
                assertEquals("START|URBAN_RUINS|SNIPER|SCOUT|NONE|NONE|NONE|NONE",message);
                GameWorld replica=new GameWorld(Arrays.asList(TankType.SNIPER,TankType.SCOUT,null,null,null,null),ArenaMap.URBAN_RUINS);
                replica.applyNetworkSnapshot(b.snapshot());assertEquals(2,replica.getAliveCount());assertFalse(replica.isSlotActive(2));
            }
        }
    }
    @Test void vacantLeadingSlotDoesNotRenumberSurvivors() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Client a=new Client(server.getPort());Client b=new Client(server.getPort());Client c=new Client(server.getPort())) {
                a.client.createRoom(TankType.ASSAULT,ArenaMap.INDUSTRIAL_WARZONE);String code=a.await("ROOM_CREATED|").split("\\|")[1];
                b.client.joinRoom(code,TankType.SCOUT);b.await("ROOM_JOINED|");c.client.joinRoom(code,TankType.SNIPER);c.await("ROOM_JOINED|");
                GameRoom room=server.getRoomManager().getRoom(code);a.close();await(()->room.getPlayerCount()==2);
                b.client.ready();c.client.ready();await(()->room.canStart(2));b.client.startMatch();
                assertEquals("START|INDUSTRIAL_WARZONE|NONE|SCOUT|SNIPER|NONE|NONE|NONE",b.await("START|"));
                GameWorld copy=new GameWorld(Arrays.asList(null,TankType.SCOUT,TankType.SNIPER,null,null,null),ArenaMap.INDUSTRIAL_WARZONE);
                copy.applyNetworkSnapshot(b.snapshot());assertFalse(copy.isSlotActive(0));assertEquals(2,copy.getAliveCount());
                c.client.sendInput(false,false,false,true,1800,1200,true);
                await(()->room.findMember(3).input.fire);b.close();assertEquals("GAME_OVER|3",c.await("GAME_OVER|"));
            }
        }
    }
    @Test void oversizedCommandsCloseTheSocketAndFreeTheRoom() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();try(Client client=new Client(server.getPort())) {
                client.client.createRoom(TankType.SCOUT,ArenaMap.CROSSFIRE);client.await("ROOM_CREATED|");
                client.client.send("X".repeat(513));assertEquals("DISCONNECTED",client.await("DISCONNECTED"));
                await(()->server.getRoomManager().getRoomCount()==0);assertFalse(client.client.isConnected());
            }
        }
    }
    @Test void sixClientServerAppliesDamageAndKillCreditOverTcp() throws Exception {
        try(MultiplayerServer server=new MultiplayerServer(0)) {
            server.start();List<Client> clients=new ArrayList<>();
            try {
                Client host=new Client(server.getPort());clients.add(host);host.client.createRoom(TankType.SNIPER,ArenaMap.INDUSTRIAL_WARZONE);
                String code=host.await("ROOM_CREATED|").split("\\|")[1];
                for(int i=1;i<6;i++){Client c=new Client(server.getPort());clients.add(c);c.client.joinRoom(code,TankType.SCOUT);c.await("ROOM_JOINED|");}
                for(Client c:clients)c.client.ready();GameRoom room=server.getRoomManager().getRoom(code);await(()->room.canStart(1));
                host.client.startMatch();host.await("START|");host.client.sendInput(false,false,false,false,150,900,true);
                GameWorld replica=new GameWorld(Arrays.asList(TankType.SNIPER,TankType.SCOUT,TankType.SCOUT,TankType.SCOUT,TankType.SCOUT,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
                Client sixth=clients.get(5);
                await(()->{String state=sixth.client.consumeSnapshot();if(state!=null)replica.applyNetworkSnapshot(state);return replica.getKills(0)==1;});
                assertEquals(0,replica.getTank(5).getHealth());assertEquals(70,replica.getPlayerDamageDealt(0),0.001);
                assertEquals(70,replica.getPlayerDamageReceived(5),0.001);assertEquals(5,replica.getAliveCount());assertTrue(room.isMatchStarted());
            }finally{clients.forEach(Client::close);}
        }
    }
    private static List<GameWorld.PlayerInput> inputs(int n,boolean right,boolean fire,double x,double y) {
        return new ArrayList<>(Collections.nCopies(n,new GameWorld.PlayerInput(false,false,false,right,x,y,fire)));
    }
    static void await(BooleanSupplier condition) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
        while(System.nanoTime()<deadline){if(condition.getAsBoolean())return;Thread.sleep(10);}fail("Timed out waiting for state transition");
    }
    static final class Client implements AutoCloseable {
        final MultiplayerClient client;final BlockingQueue<String> events=new LinkedBlockingQueue<>();
        Client(int port)throws Exception{client=new MultiplayerClient("127.0.0.1",port,events::add);}
        String await(String prefix)throws Exception {
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
            while(System.nanoTime()<deadline){String event=events.poll(100,TimeUnit.MILLISECONDS);if(event!=null && event.startsWith(prefix))return event;}
            throw new AssertionError("No event "+prefix+" received");
        }
        String snapshot()throws Exception{String[] value={null};SixPlayerTest.await(()->{value[0]=client.consumeSnapshot();return value[0]!=null;});return value[0];}
        public void close(){client.close();}
    }
}
