package com.tankarena;

/** Local diagnostic used to compare unchanged player input with bot navigation over time. */
public final class StationaryAiReproduction {
    public static void main(String[] args) {
        for(ArenaMap map:ArenaMap.values()) {
            if(map.isLargeArena())continue;
            GameWorld world=new GameWorld(TankType.ASSAULT,TankType.GUARDIAN,map,true);
            double lastX=world.getEnemyX(),lastY=world.getEnemyY();
            for(int second=1;second<=20;second++) {
                for(int step=0;step<60;step++)world.update(1.0/60,false,false,false,false,105,310,false);
                System.out.printf(java.util.Locale.ROOT,"%s t=%d moved=%.2f pos=(%.1f,%.1f) shots=%d playerHP=%.0f visible=%s%n",
                        map,second,Math.hypot(world.getEnemyX()-lastX,world.getEnemyY()-lastY),world.getEnemyX(),world.getEnemyY(),world.getEnemyShotsFired(),world.getPlayerHealth(),world.hasLineOfSight());
                lastX=world.getEnemyX();lastY=world.getEnemyY();
            }
        }
    }
    private StationaryAiReproduction() { }
}
