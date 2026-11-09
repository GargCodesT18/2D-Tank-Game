package com.tankarena;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MatchResultTest {
    @Test void soloVictoryDefeatAndSimultaneousDestructionHaveDistinctOutcomes() {
        GameWorld world=new GameWorld();assertNull(world.soloOutcome());
        assertThrows(IllegalStateException.class,()->MatchResult.solo(world,DifficultyProfile.NORMAL,1));
        world.killPlayer(1);assertEquals(MatchResult.Outcome.VICTORY,MatchResult.solo(world,DifficultyProfile.HARD,10).outcome());
        world.reset();world.killPlayer(0);assertEquals(MatchResult.Outcome.DEFEAT,MatchResult.solo(world,DifficultyProfile.EASY,20).outcome());
        world.killPlayer(1);assertEquals(MatchResult.Outcome.DRAW,MatchResult.solo(world,DifficultyProfile.NORMAL,30).outcome());
    }
    @Test void multiplayerUsesCompletedServerOutcomeAndRetainsTiedCombatRanks() {
        GameWorld server=new GameWorld(Collections.nCopies(6,TankType.SCOUT),ArenaMap.URBAN_RUINS);
        GameWorld client=new GameWorld(Collections.nCopies(6,TankType.SCOUT),ArenaMap.URBAN_RUINS);
        assertThrows(IllegalStateException.class,()->MatchResult.multiplayer(client,1,id->"Pilot "+id));
        for(int i=0;i<5;i++)server.killPlayer(i);
        client.applyNetworkSnapshot(server.networkSnapshot(42,true));
        MatchResult win=MatchResult.multiplayer(client,6,id->"Pilot "+id),loss=MatchResult.multiplayer(client,1,id->"Pilot "+id);
        assertEquals(MatchResult.Outcome.VICTORY,win.outcome());assertEquals("Pilot 6",win.winnerName());assertEquals(6,win.participants().size());
        assertEquals(MatchResult.Outcome.DEFEAT,loss.outcome());assertEquals(1,win.local().rank());
        assertTrue(win.participants().stream().filter(p->p.id()!=6).allMatch(p->p.rank()==2));
        server.killPlayer(5);client.applyNetworkSnapshot(server.networkSnapshot(43,true));
        MatchResult draw=MatchResult.multiplayer(client,6,id->"Pilot "+id);assertEquals(MatchResult.Outcome.DRAW,draw.outcome());
        assertTrue(draw.participants().stream().allMatch(p->p.rank()==1));
    }
    @Test void survivalFlagCannotOverrideAuthoritativeResult() {
        GameWorld server=new GameWorld(List.of(TankType.ASSAULT,TankType.SCOUT),ArenaMap.TRAINING_GROUNDS);
        server.killPlayer(0);String[] packet=server.networkSnapshot(11,true).split("\\|",-1);
        // Even an inconsistent alive flag cannot silently award victory to the local client.
        String[] tank=packet[2].split(",");tank[4]="100";packet[2]=String.join(",",tank);
        GameWorld client=new GameWorld(List.of(TankType.ASSAULT,TankType.SCOUT),ArenaMap.TRAINING_GROUNDS);
        client.applyNetworkSnapshot(String.join("|",packet));assertTrue(client.isPlayerAlive());
        assertEquals(MatchResult.Outcome.DEFEAT,MatchResult.multiplayer(client,1,id->"Pilot "+id).outcome());
    }
    @Test void actualCombatStatisticsAreFrozenAcrossReplay() {
        GameWorld world=new GameWorld(List.of(TankType.SNIPER,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        for(int i=0;i<50;i++)world.updateMultiplayer(.05,List.of());
        world.getTank(0).moveTo(80,80);world.getTank(1).moveTo(240,80);
        for(int i=0;i<80;i++)world.updateMultiplayer(.05,List.of(new GameWorld.PlayerInput(false,false,false,false,240,80,true)));
        GameWorld replica=new GameWorld(List.of(TankType.SNIPER,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE);
        replica.applyNetworkSnapshot(world.networkSnapshot(6,true));MatchResult report=MatchResult.multiplayer(replica,1,id->"Pilot "+id);
        assertEquals(1,report.local().kills());assertEquals(70,report.local().dealt());assertEquals(70,report.participants().get(1).received());
        assertEquals(world.getPlayerShotsFired(0),report.local().shots());assertEquals(world.getPlayerShotsHit(0),report.local().hits());
        assertEquals(100.0*report.local().hits()/report.local().shots(),report.local().accuracy(),.51);
        world.resetMultiplayer(List.of(TankType.SNIPER,TankType.SCOUT));assertEquals(1,report.local().kills());assertEquals(0,world.getKills(0));
        assertThrows(UnsupportedOperationException.class,()->report.participants().clear());
    }
    @Test void regeneratedHealthDoesNotEraseActualDamageFromFinalReport() {
        GameWorld world=new GameWorld(List.of(TankType.ASSAULT,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE);
        for(int i=0;i<40;i++)world.updateMultiplayer(.05,List.of());world.getTank(0).moveTo(80,80);world.getTank(1).moveTo(280,80);
        var firing=List.of(new GameWorld.PlayerInput(false,false,false,false,280,80,true));
        while(world.getPlayerShotsFired(0)<3)world.updateMultiplayer(.05,firing);
        for(int i=0;i<20;i++)world.updateMultiplayer(.05,List.of());assertEquals(40,world.getTank(1).getHealth(),1e-7);
        for(int i=0;i<160;i++)world.updateMultiplayer(.05,List.of());assertTrue(world.getTank(1).getHealth()>40);
        assertEquals(60,world.getPlayerDamageReceived(1));
        for(int i=0;i<200&&world.getKills(0)==0;i++)world.updateMultiplayer(.05,firing);assertEquals(1,world.getKills(0));
        GameWorld replica=new GameWorld(List.of(TankType.ASSAULT,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE);
        replica.applyNetworkSnapshot(world.networkSnapshot(15,true));MatchResult report=MatchResult.multiplayer(replica,1,id->"Pilot "+id);
        assertTrue(report.local().dealt()>100);assertEquals(world.getPlayerDamageReceived(1),report.participants().get(1).received());
        assertEquals(world.getPlayerDamageDealt(0),report.local().dealt());assertEquals(MatchResult.Outcome.VICTORY,report.outcome());
    }
    @Test void resultCuesAreDistinctOriginalLocalAssets() throws Exception {
        Set<Integer> hashes=new HashSet<>();
        for(String cue:List.of("victory","defeat","draw")) {
            byte[] bytes;try(var in=MatchResultTest.class.getResourceAsStream("/audio/"+cue+".wav")){assertNotNull(in);bytes=in.readAllBytes();}
            hashes.add(Arrays.hashCode(bytes));assertTrue(bytes.length>20000&&bytes.length<100000);
        }assertEquals(3,hashes.size());
    }
}
