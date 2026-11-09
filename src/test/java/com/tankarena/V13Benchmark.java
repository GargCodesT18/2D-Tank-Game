package com.tankarena;

import java.util.*;
import java.lang.management.ManagementFactory;
import javafx.scene.paint.Color;

/** Accelerated sustained CPU/heap probe; presentation pulses are measured separately on the desktop. */
public final class V13Benchmark {
    public static void main(String[] args) {
        System.out.printf("Java %s; maximum heap %.1f MiB; %d processors%n",System.getProperty("java.version"),Runtime.getRuntime().maxMemory()/1048576.0,Runtime.getRuntime().availableProcessors());
        for(ArenaMap map:ArenaMap.values()) {
            GameWorld world=new GameWorld(TankType.GUARDIAN,TankType.SCOUT,map,true,new Random(42));world.configureSinglePlayer(DifficultyProfile.HARD,5);world.configureVisuals(GraphicsQuality.HIGH,false,true);
            for(Tank tank:world.getTanks())tank.takeDamage(tank.getMaxHealth()*.55);
            long[] samples=new long[12000];long peakHeap=0,regenerationTicks=0;int maxExpansion=0,maxParticles=0,resets=0;double firstShot=-1;
            for(int step=0;step<15000;step++) {
                if(!world.isPlayerAlive()||world.getAliveEnemyCount()<5){world.reset();resets++;}
                for(Tank tank:world.getTanks())if(tank.getHealth()<tank.getMaxHealth()*.2)tank.applyPowerUp(PowerUpType.REPAIR);
                long before=System.nanoTime();world.update(1.0/60,false,false,false,false,world.getEnemyX(),world.getEnemyY(),false);
                if(step%30==0)world.getVisuals().burst(world.getPlayerX(),world.getPlayerY(),150,Color.ORANGE,1);
                world.updateVisuals(1.0/60);if(step>=3000)samples[step-3000]=System.nanoTime()-before;
                if(firstShot<0&&world.getEnemyShotsFired()>0)firstShot=step/60.0;
                for(Tank tank:world.getTanks())if(tank.isRegenerating())regenerationTicks++;
                maxExpansion=Math.max(maxExpansion,world.getNavigation().lastExpansions());maxParticles=Math.max(maxParticles,world.getVisuals().activeCount());
                if(step%100==0)peakHeap=Math.max(peakHeap,ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
            }
            double mean=Arrays.stream(samples).average().orElseThrow()/1e6;Arrays.sort(samples);NavigationGrid nav=world.getNavigation();
            System.out.printf(Locale.ROOT,"%s / 5 HARD / 250 simulated seconds: mean %.3f ms, p95 %.3f, p99 %.3f, max %.3f; heap observed <= %.1f MiB; particles <= %d; regeneration tank-ticks %d; first shot %.2fs; resets %d%n",map,mean,samples[11400]/1e6,samples[11880]/1e6,samples[11999]/1e6,peakHeap/1048576.0,maxParticles,regenerationTicks,firstShot,resets);
            System.out.printf(Locale.ROOT,"  Navigation: %d requests, %d builds, mean request %.3f ms, max %.3f ms, maximum observed expansions %d / %d%n",nav.requests(),nav.builds(),nav.requests()==0?0:nav.totalPathNanos()/1e6/nav.requests(),nav.maxPathNanos()/1e6,maxExpansion,NavigationGrid.MAX_EXPANSIONS);
        }
    }
}
