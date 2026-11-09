package com.tankarena;

import java.util.*;

/** Bounded repeatable CPU benchmark; healing keeps the five-bot workload active during the soak. */
public final class GameplayBenchmark {
    public static void main(String[] args) {
        for(ArenaMap map:ArenaMap.values()) {
            GameWorld world=new GameWorld(TankType.GUARDIAN,TankType.SCOUT,map,true,new Random(42));world.configureSinglePlayer(DifficultyProfile.HARD,5);
            world.configureVisuals(GraphicsQuality.HIGH,false,true);
            long[] samples=new long[12000];long maxParticles=0,maxTracks=0;int resets=0;
            for(int step=0;step<15000;step++) {
                if(!world.isPlayerAlive()||world.getAliveEnemyCount()<5){world.reset();resets++;}
                for(Tank tank:world.getTanks())if(tank.getHealth()<tank.getMaxHealth())tank.applyPowerUp(PowerUpType.REPAIR);
                long before=System.nanoTime();world.update(1.0/60,false,false,false,false,world.getEnemyX(),world.getEnemyY(),false);
                if(step%30==0)world.getVisuals().burst(world.getPlayerX(),world.getPlayerY(),150,javafx.scene.paint.Color.ORANGE,1);
                world.updateVisuals(1.0/60);
                if(step>=3000)samples[step-3000]=System.nanoTime()-before;
                maxParticles=Math.max(maxParticles,world.getVisuals().activeCount());maxTracks=Math.max(maxTracks,world.getVisuals().activeTracks());
            }
            double mean=Arrays.stream(samples).average().orElseThrow()/1e6;Arrays.sort(samples);
            System.out.printf(Locale.ROOT,"%s / 5 HARD bots / 250 simulated seconds: mean %.3f ms, p95 %.3f ms, p99 %.3f ms, max %.3f ms; particles <= %d; tracks <= %d; resets %d%n",
                    map,mean,samples[11400]/1e6,samples[11880]/1e6,samples[11999]/1e6,maxParticles,maxTracks,resets);
        }
    }
    private GameplayBenchmark() { }
}
