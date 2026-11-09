package com.tankarena;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class LargeArenaTest {
    @ParameterizedTest @EnumSource(value=ArenaMap.class,names={"INDUSTRIAL_WARZONE","DESERT_OUTPOST","URBAN_RUINS"})
    void expandedGeometryHasFairSpawnsSuppliesAndConnectedCombatZones(ArenaMap map) {
        assertTrue(MapValidator.validate(map).isEmpty(),()->MapValidator.validate(map).toString());
        GameWorld world=new GameWorld(TankType.GUARDIAN,map);NavigationGrid grid=world.getNavigation();
        for(double[] point:map.powerUpPoints())assertTrue(world.hasPowerUpSpawnPoint(point[0],point[1]),map+" blocked supplies "+Arrays.toString(point));
        for(int slot=0;slot<6;slot++) {
            double cover=MapValidator.coverDistance(map.getSpawnX(slot),map.getSpawnY(slot),map.createWalls());assertTrue(cover>=180&&cover<=260,map+" cover distance "+cover);
            for(double[] zone:map.combatZones()) {
                var path=grid.path(map.getSpawnX(slot),map.getSpawnY(slot),zone[0],zone[1]);assertFalse(path.isEmpty(),map+" disconnected zone");
                double x=map.getSpawnX(slot),y=map.getSpawnY(slot);
                for(var p:path){assertTrue(grid.clearSegment(x,y,p.x(),p.y()));x=p.x();y=p.y();}
                assertEquals(zone[0],x,1e-7);assertEquals(zone[1],y,1e-7);assertTrue(grid.lastExpansions()<=NavigationGrid.MAX_EXPANSIONS);
            }
        }
        for(Wall wall:map.createWalls())assertTrue(map.createWalls().stream().anyMatch(other->
                other.getX()==map.getWidth()-wall.getX()-wall.getWidth()&&other.getY()==map.getHeight()-wall.getY()-wall.getHeight()
                &&other.getWidth()==wall.getWidth()&&other.getHeight()==wall.getHeight()&&other.isDestructible()==wall.isDestructible()));
    }
    @Test void targetDimensionsAndCompactMapsArePreserved() {
        assertEquals(2800,ArenaMap.INDUSTRIAL_WARZONE.getWidth());assertEquals(1800,ArenaMap.INDUSTRIAL_WARZONE.getHeight());
        assertEquals(3200,ArenaMap.DESERT_OUTPOST.getWidth());assertEquals(2000,ArenaMap.DESERT_OUTPOST.getHeight());
        assertEquals(3000,ArenaMap.URBAN_RUINS.getWidth());assertEquals(2000,ArenaMap.URBAN_RUINS.getHeight());
        for(ArenaMap map:List.of(ArenaMap.TRAINING_GROUNDS,ArenaMap.FORTRESS,ArenaMap.CROSSFIRE)){assertEquals(1000,map.getWidth());assertEquals(620,map.getHeight());}
    }
    @ParameterizedTest @EnumSource(value=ArenaMap.class,names={"INDUSTRIAL_WARZONE","DESERT_OUTPOST","URBAN_RUINS"})
    void hardBotsFindAStationaryHumanWithoutKnowingHiddenSpawnPositions(ArenaMap map) {
        GameWorld world=new GameWorld(TankType.GUARDIAN,TankType.SCOUT,map,true,new Random(42));world.configureSinglePlayer(DifficultyProfile.HARD,5);
        for(int i=0;i<3600&&world.getEnemyShotsFired()==0;i++) {
            world.getTank(0).applyPowerUp(PowerUpType.REPAIR);
            world.update(1.0/60,false,false,false,false,0,0,false);
        }
        assertTrue(world.getEnemyShotsFired()>0,map+" had no encounter within 60 simulated seconds");
        assertEquals(map.getSpawnX(0),world.getPlayerX());assertEquals(map.getSpawnY(0),world.getPlayerY());
    }
    @Test void gridAndSegmentAgreeAtExpandedObstacleBoundary() {
        NavigationGrid grid=new NavigationGrid(1000,620,List.of(new Wall(350,250,80,100)));
        assertTrue(grid.clearSegment(300,300,324,300));assertTrue(grid.clearSegment(324,300,324,348));
        assertFalse(grid.clearSegment(300,300,500,300));
    }
    @Test void tankSlidingInsideNavigationPaddingCanEscapeWithoutCrossingCover() {
        NavigationGrid grid=new NavigationGrid(3000,2000,List.of(new Wall(350,250,80,100)));
        assertFalse(grid.clear(326,300));assertTrue(grid.clearSegment(326,300,280,300));
        var path=grid.path(326,300,100,100);assertFalse(path.isEmpty());
        assertFalse(grid.clearSegment(326,300,500,300));assertTrue(grid.path(360,300,100,100).isEmpty());
    }
    @Test void cameraClampsAndRoundTripsAfterWorldSizeAndViewportChange() {
        BattleCamera camera=new BattleCamera();
        for(ArenaMap map:ArenaMap.values())for(int[] size:new int[][]{{900,600},{1280,800},{1920,1080}}) {
            for(int n=0;n<100;n++)camera.update(size[0],size[1],map.getWidth(),map.getHeight(),map.getWidth(),map.getHeight(),.05);
            assertTrue(camera.getX()>=0&&camera.getX()+camera.getViewWidth()<=map.getWidth()+1e-7);
            assertTrue(camera.getY()>=0&&camera.getY()+camera.getViewHeight()<=map.getHeight()+1e-7);
            assertEquals(1234,camera.worldX(camera.screenX(1234)),1e-7);assertEquals(731,camera.worldY(camera.screenY(731)),1e-7);
        }
    }
}
