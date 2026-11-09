package com.tankarena;

import java.util.*;

/** Repeatable simulation + snapshot encode/decode benchmark, separate from rendering FPS. */
public final class SimulationBenchmark {
    public static void main(String[] args) {
        System.out.println("Java "+System.getProperty("java.version")+" / "+System.getProperty("os.name")+" / CPUs "+Runtime.getRuntime().availableProcessors());
        for(ArenaMap map:new ArenaMap[]{ArenaMap.INDUSTRIAL_WARZONE,ArenaMap.DESERT_OUTPOST,ArenaMap.URBAN_RUINS}) {
            GameWorld server=new GameWorld(Collections.nCopies(6,TankType.SCOUT),map,new Random(42));
            GameWorld client=new GameWorld(Collections.nCopies(6,TankType.SCOUT),map,new Random(43));
            long[] times=new long[12000];long bytes=0;
            com.sun.management.ThreadMXBean bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
            long allocated=bean.isThreadAllocatedMemorySupported()?bean.getThreadAllocatedBytes(Thread.currentThread().getId()):0;
            for(int step=0;step<15000;step++) {
                if(step%900==0)server.resetMultiplayer(Collections.nCopies(6,TankType.SCOUT));
                List<GameWorld.PlayerInput> inputs=new ArrayList<>();
                for(int slot=0;slot<6;slot++)inputs.add(new GameWorld.PlayerInput(step%120<60,false,step%240<120,step%240>=120,map.getWidth()/2,map.getHeight()/2,true));
                long before=System.nanoTime();server.updateMultiplayer(1.0/30,inputs);
                String snapshot=server.networkSnapshot(step/30.0,false);client.applyNetworkSnapshot(snapshot);
                if(step>=3000){times[step-3000]=System.nanoTime()-before;bytes+=snapshot.length();}
            }
            long allocation=bean.isThreadAllocatedMemorySupported()?bean.getThreadAllocatedBytes(Thread.currentThread().getId())-allocated:0;
            long sum=Arrays.stream(times).sum();Arrays.sort(times);
            System.out.printf(Locale.ROOT,"%s: mean %.3f ms, p95 %.3f ms, p99 %.3f ms, max %.3f ms; %.0f bytes/snapshot; allocation %.0f bytes/iteration (includes inputs, warmup)%n",
                    map.name(),sum/1e6/times.length,times[(int)(times.length*.95)]/1e6,times[(int)(times.length*.99)]/1e6,times[times.length-1]/1e6,bytes/(double)times.length,allocation/15000.0);
        }
    }
}
