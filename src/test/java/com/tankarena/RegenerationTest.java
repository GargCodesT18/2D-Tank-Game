package com.tankarena;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RegenerationTest {
    private static Tank tank(TankType type) { return new Tank(100,100,type,Color.GREEN,false); }
    private static void advance(Tank tank,double seconds) {
        for(int i=0;i<(int)Math.round(seconds*100);i++)tank.updateRegeneration(.01,RegenerationRules.DEFAULT);
    }
    @ParameterizedTest @EnumSource(TankType.class)
    void delayRateAndCapUseEachClassesMaximumHp(TankType type) {
        Tank t=tank(type);t.takeDamage(type.getHealth()*.6);
        advance(t,5.9);assertEquals(type.getHealth()*.4,t.getHealth(),1e-7);assertFalse(t.isRegenerating());
        advance(t,1.1);assertEquals(type.getHealth()*.43,t.getHealth(),1e-7);assertTrue(t.isRegenerating());
        advance(t,30);assertEquals(type.getHealth()*.70,t.getHealth(),1e-7);
    }
    @Test void crossingDelayOnlyHealsEligibleFractionOfStep() {
        Tank t=tank(TankType.ASSAULT);t.takeDamage(60);t.updateRegeneration(5.99,RegenerationRules.DEFAULT);
        t.updateRegeneration(.05,RegenerationRules.DEFAULT);assertEquals(40.12,t.getHealth(),1e-8);
    }
    @Test void damageInterruptsAndRestartsDelayIncludingShieldedDamage() {
        Tank t=tank(TankType.ASSAULT);t.takeDamage(60);advance(t,7);assertTrue(t.isRegenerating());
        t.applyPowerUp(PowerUpType.SHIELD);assertEquals(5,t.takeDamage(10));assertFalse(t.isRegenerating());
        double hp=t.getHealth();advance(t,6);assertEquals(hp,t.getHealth(),1e-7);advance(t,1);assertEquals(hp+3,t.getHealth(),1e-7);
    }
    @Test void deadTanksNeverHealAndPickupsCanExceedPassiveCap() {
        Tank t=tank(TankType.ASSAULT);t.takeDamage(60);advance(t,30);assertEquals(70,t.getHealth(),1e-7);
        t.applyPowerUp(PowerUpType.REPAIR);assertFalse(t.isRegenerating());assertEquals(100,t.getHealth(),1e-7);advance(t,30);assertEquals(100,t.getHealth());
        t.takeDamage(200);advance(t,100);t.applyPowerUp(PowerUpType.REPAIR);assertEquals(0,t.getHealth());assertFalse(t.isRegenerating());
    }
    @Test void soloPauseFreezesRegenerationAndReplayResetsIt() {
        GameWorld world=new GameWorld(false);SinglePlayerSession session=new SinglePlayerSession(world);
        world.getTank(0).takeDamage(60);var idle=new GameWorld.PlayerInput(false,false,false,false,100,100,false);
        for(int i=0;i<140;i++)session.advance(.05,idle);assertEquals(43,world.getPlayerHealth(),1e-7);
        session.pause();for(int i=0;i<1000;i++)session.advance(.05,idle);assertEquals(43,world.getPlayerHealth(),1e-7);
        session.resume();session.advance(.05,idle);assertEquals(43.15,world.getPlayerHealth(),1e-7);
        session.reset();assertEquals(100,world.getPlayerHealth());assertFalse(world.getTank(0).isRegenerating());assertEquals(0,session.elapsed());
    }
    @Test void allSixStationarySlotsHealOnServerAndPresentationNeverSimulatesHealing() {
        GameWorld server=new GameWorld(Collections.nCopies(6,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE);
        for(Tank t:server.getTanks())t.takeDamage(60);
        for(int i=0;i<140;i++)server.updateMultiplayer(.05,Collections.emptyList());
        for(Tank t:server.getTanks())assertEquals(43,t.getHealth(),1e-7);
        GameWorld client=new GameWorld(Collections.nCopies(6,TankType.ASSAULT),ArenaMap.INDUSTRIAL_WARZONE);
        client.applyNetworkSnapshot(server.networkSnapshot(7,false));
        for(int i=0;i<1000;i++)client.updateEffects(.05);
        assertEquals(43,client.getPlayerHealth(),1e-7);
        assertThrows(IllegalStateException.class,()->client.updateMultiplayer(.05,List.of()));
        server.updateMultiplayer(.05,List.of());client.applyNetworkSnapshot(server.networkSnapshot(7.05,false));
        assertEquals(server.getPlayerHealth(),client.getPlayerHealth());assertTrue(client.getTank(0).isRegenerating());
        assertEquals(0,server.getPlayerDamageDealt(0));assertEquals(0,server.getPlayerShotsFired(0));
    }
    @Test void botAndHumanUseIdenticalRules() {
        GameWorld world=new GameWorld(false);world.getTank(0).takeDamage(60);world.getTank(1).takeDamage(96);
        for(int i=0;i<140;i++)world.update(.05,false,false,false,false,0,0,false);
        assertEquals(world.getTank(0).getHealth()/100,world.getTank(1).getHealth()/160,1e-7);
    }
    @Test void invalidConfigurationIsRejected() {
        assertThrows(IllegalArgumentException.class,()->new RegenerationRules(-1,.03,.7));
        assertThrows(IllegalArgumentException.class,()->new RegenerationRules(6,Double.NaN,.7));
        assertThrows(IllegalArgumentException.class,()->new RegenerationRules(6,.03,1.1));
    }
}
