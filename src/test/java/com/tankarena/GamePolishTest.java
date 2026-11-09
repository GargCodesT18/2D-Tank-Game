package com.tankarena;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.*;
import javafx.scene.paint.Color;
import static org.junit.jupiter.api.Assertions.*;

class GamePolishTest {
    @Test void frameClockIgnoresNestedOldTimestampsAndCapsLargeGaps() {
        FrameClock clock=new FrameClock();assertEquals(0,clock.tick(1000));assertEquals(.000001,clock.tick(2000));
        assertEquals(0,clock.tick(1500));assertEquals(.000001,clock.tick(3000));assertEquals(.05,clock.tick(1_000_000_000));
        clock.reset();assertEquals(0,clock.tick(2_000_000_000));
    }
    @Test void stationaryHumanDoesNotLeaveBotOscillatingAtCrossfireCover() {
        GameWorld world=new GameWorld(TankType.ASSAULT,TankType.GUARDIAN,ArenaMap.CROSSFIRE,true,new Random(5));
        for(int i=0;i<9*60;i++)world.update(1.0/60,false,false,false,false,105,310,false);
        double x=world.getEnemyX(),y=world.getEnemyY();
        for(int i=0;i<5*60;i++)world.update(1.0/60,false,false,false,false,105,310,false);
        assertEquals(105,world.getPlayerX());assertEquals(310,world.getPlayerY());
        assertTrue(Math.hypot(world.getEnemyX()-x,world.getEnemyY()-y)>20 || !world.isPlayerAlive(),
                "A live stationary target must not leave the bot oscillating forever beside cover");
    }
    @Test void stationaryTargetIsAcquiredAndAttackedAfterReactionAndCooldown() {
        GameWorld world=new GameWorld(TankType.ASSAULT,TankType.GUARDIAN,ArenaMap.TRAINING_GROUNDS,true,new Random(3));
        double start=world.getEnemyX();
        for(int i=0;i<6;i++)world.update(1.0/60,false,false,false,false,105,310,false);
        assertEquals(0,world.getEnemyShotsFired());assertTrue(world.getEnemyFireTimer()<TankType.GUARDIAN.getFireCooldown());
        for(int i=0;i<20*60;i++)world.update(1.0/60,false,false,false,false,105,310,false);
        assertTrue(world.getEnemyX()<start-50);assertTrue(world.getEnemyShotsFired()>1);
        assertTrue(world.getPlayerHealth()<world.getPlayerMaxHealth());assertEquals(105,world.getPlayerX());
    }
    @Test void pauseFreezesTheActualSessionClockWorldAndCooldowns() {
        GameWorld world=new GameWorld();SinglePlayerSession session=new SinglePlayerSession(world);
        var idle=new GameWorld.PlayerInput(false,false,false,false,105,310,false);
        for(int i=0;i<30;i++)session.advance(1.0/60,idle);
        session.pause();String before=world.networkSnapshot(0,false);double elapsed=session.elapsed(),cooldown=world.getEnemyFireTimer();
        for(int i=0;i<600;i++)session.advance(1.0/60,idle);
        assertEquals(before,world.networkSnapshot(0,false));assertEquals(elapsed,session.elapsed());assertEquals(cooldown,world.getEnemyFireTimer());
        session.resume();session.advance(1.0/60,idle);assertTrue(session.elapsed()>elapsed);
    }
    @ParameterizedTest @EnumSource(ArenaMap.class)
    void autonomousBotsAndTankSizedPathsWorkOnEveryMap(ArenaMap map) {
        List<Wall> walls=map.createWalls();NavigationGrid grid=new NavigationGrid(map.getWidth(),map.getHeight(),walls);
        var path=grid.path(map.getSpawnX(0),map.getSpawnY(0),map.getSpawnX(1),map.getSpawnY(1));
        assertFalse(path.isEmpty(),map.name());double x=map.getSpawnX(0),y=map.getSpawnY(0);
        for(var point:path){assertTrue(grid.clearSegment(x,y,point.x(),point.y()),map.name());x=point.x();y=point.y();}
        assertTrue(grid.lastExpansions()<=NavigationGrid.MAX_EXPANSIONS);
        GameWorld world=new GameWorld(TankType.GUARDIAN,TankType.SCOUT,map,true,new Random(17));world.configureSinglePlayer(DifficultyProfile.NORMAL,3);
        double[] sx={world.getTank(1).getX(),world.getTank(2).getX(),world.getTank(3).getX()};
        double[] sy={world.getTank(1).getY(),world.getTank(2).getY(),world.getTank(3).getY()};
        double[] travel=new double[3];
        for(int i=0;i<120;i++) {
            world.update(1.0/60,false,false,false,false,100,300,false);
            for(int n=1;n<=3;n++){Tank t=world.getTank(n);travel[n-1]+=Math.hypot(t.getX()-sx[n-1],t.getY()-sy[n-1]);sx[n-1]=t.getX();sy[n-1]=t.getY();}
        }
        // A legitimate strafe can finish near its starting point; measure actual travel instead.
        for(int i=1;i<=3;i++)assertTrue(travel[i-1]>10,map+" bot "+i);
    }
    @Test void destroyedCoverInvalidatesNavigationWithoutChangingGeometry() {
        Wall barrier=new Wall(280,0,40,400,true);NavigationGrid grid=new NavigationGrid(600,400,List.of(barrier));
        assertTrue(grid.path(100,200,500,200).isEmpty());int builds=grid.builds();barrier.takeDamage(100);
        assertFalse(grid.path(100,200,500,200).isEmpty());assertEquals(builds+1,grid.builds());
        assertFalse(grid.refresh());assertFalse(barrier.intersects(290,190,310,210));
    }
    @ParameterizedTest @EnumSource(DifficultyProfile.class)
    void difficultyUsesOriginalTankStatsAndSupportsFiveIndependentBots(DifficultyProfile difficulty) {
        GameWorld world=new GameWorld();world.configureSinglePlayer(difficulty,5);assertEquals(5,world.getBotCount());assertEquals(5,world.getAliveEnemyCount());
        for(Tank tank:world.getTanks()){assertEquals(tank.getType().getHealth(),tank.getHealth());assertEquals(tank.getType().getDamage(),tank.getBaseDamage());}
        for(int i=0;i<60;i++)world.update(1.0/60,false,false,false,false,105,310,false);
        assertEquals(0,world.getPlayerShotsFired());assertTrue(world.getNavigation().requests()<40);
    }
    @Test void hiddenTargetsDoNotImmediatelyBecomeKnown() {
        GameWorld world=new GameWorld(TankType.ASSAULT,TankType.SCOUT,ArenaMap.FORTRESS,true,new Random(2));
        assertFalse(world.hasLineOfSight());world.update(.05,false,false,false,false,105,310,false);
        assertEquals(BotController.State.PATROL,world.getBotState(0));assertEquals(0,world.getEnemyShotsFired());
    }
    @Test void effectsAreBoundedAndNeverMutateAuthority() {
        GameWorld world=new GameWorld(List.of(TankType.SCOUT,TankType.SCOUT),ArenaMap.INDUSTRIAL_WARZONE,new Random(2));
        String before=world.networkSnapshot(0,false);world.configureVisuals(GraphicsQuality.HIGH,false,true);world.updateVisuals(.01);
        CombatEffects effects=world.getVisuals();for(int i=0;i<100;i++)effects.burst(150,300,100,Color.ORANGE,0);
        assertEquals(600,effects.activeCount());effects.configure(GraphicsQuality.LOW,true,false);assertTrue(effects.activeCount()<=100);
        for(int i=0;i<60;i++)world.updateVisuals(.05);
        assertEquals(0,effects.activeCount());assertEquals(0,effects.shakeX());assertEquals(0,effects.shakeY());assertEquals(before,world.networkSnapshot(0,false));
    }
    @Test void invalidSkirmishSetupIsRejected() {
        GameWorld world=new GameWorld();assertThrows(IllegalArgumentException.class,()->world.configureSinglePlayer(DifficultyProfile.NORMAL,0));
        assertThrows(IllegalArgumentException.class,()->world.configureSinglePlayer(DifficultyProfile.NORMAL,6));
        assertThrows(IllegalArgumentException.class,()->world.configureSinglePlayer(null,2));
    }
    @Test void originalAudioAssetsAreBoundedMonoPcm() throws Exception {
        for(String name:List.of("click","fire","impact","explosion","music")) {
            var resource=GamePolishTest.class.getResource("/audio/"+name+".wav");assertNotNull(resource);
            try(var audio=javax.sound.sampled.AudioSystem.getAudioInputStream(resource)) {
                assertEquals(1,audio.getFormat().getChannels());assertEquals(16,audio.getFormat().getSampleSizeInBits());
                assertEquals(22050,audio.getFormat().getSampleRate());assertTrue(audio.getFrameLength()>100);assertTrue(audio.getFrameLength()<=22050*12);
            }
        }
    }
}
