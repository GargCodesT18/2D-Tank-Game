package com.tankarena;

import java.util.*;

/** Per-bot perception, memory, decisions and movement. No keyboard or frontend dependency. */
final class BotController {
    enum State { PATROL,SEARCH,CHASE,ATTACK,RETREAT,REPOSITION }
    private final Tank tank;
    private final DifficultyProfile difficulty;
    private final NavigationGrid navigation;
    private final Random random;
    private State state=State.PATROL;
    private double reaction,cooldown,repath,memory,aim,rememberX,rememberY,stuck,previousX,previousY,decision,avoidance;
    private int side,patrol,index;
    private boolean previouslyVisible;
    private List<NavigationGrid.Point> path=List.of();
    BotController(Tank tank,DifficultyProfile difficulty,NavigationGrid navigation,Random random) {
        this.tank=tank;this.difficulty=difficulty;this.navigation=navigation;this.random=random;
        reaction=difficulty.reaction;cooldown=tank.effectiveCooldown();side=random.nextBoolean()?1:-1;
        previousX=tank.getX();previousY=tank.getY();aim=tank.getTurretAngle();
    }
    void update(GameWorld world,Tank target,double dt) {
        if(!tank.isAlive()||!target.isAlive())return;
        boolean changed=navigation.refresh();
        cooldown=Math.max(0,cooldown-dt);repath-=dt;decision-=dt;memory=Math.max(0,memory-dt);avoidance=Math.max(0,avoidance-dt);
        boolean visible=world.hasLineOfSight(tank,target)&&Math.hypot(target.getX()-tank.getX(),target.getY()-tank.getY())<900;
        if(visible&&!previouslyVisible)reaction=difficulty.reaction;
        previouslyVisible=visible;reaction-=dt;
        if(visible&&reaction<=0) {
            rememberX=target.getX();rememberY=target.getY();memory=difficulty.memorySeconds;
            aim=Math.atan2(rememberY-tank.getY(),rememberX-tank.getX())+Math.toRadians(random.nextDouble(-difficulty.aimErrorDegrees,difficulty.aimErrorDegrees));
            reaction=difficulty.reaction;
        }
        double distance=Math.hypot(rememberX-tank.getX(),rememberY-tank.getY());
        double range=switch(tank.getType()){case SNIPER->600;case GUARDIAN->340;case SCOUT->310;case ASSAULT->400;};
        double retreat=switch(tank.getType()){case SNIPER->320;case GUARDIAN->125;case SCOUT->160;case ASSAULT->190;};
        if(visible&&memory>0)state=distance<retreat||tank.getHealth()<tank.getMaxHealth()*.22?State.RETREAT:distance>range?State.CHASE:State.ATTACK;
        else state=memory>0?State.SEARCH:State.PATROL;
        if(decision<=0){side*=-1;decision=2+random.nextDouble()*2;}
        double goalX=rememberX,goalY=rememberY,speed=tank.effectiveSpeed();
        if(state==State.PATROL) {
            double[][] goals=world.getWidth()>1000?world.getCombatZones():new double[][]{{world.getWidth()/2,world.getHeight()/2},{world.getWidth()*.25,world.getHeight()*.2},
                    {world.getWidth()*.75,world.getHeight()*.8},{world.getWidth()*.25,world.getHeight()*.8},{world.getWidth()*.75,world.getHeight()*.2}};
            goalX=goals[patrol%goals.length][0];goalY=goals[patrol%goals.length][1];
            if(Math.hypot(goalX-tank.getX(),goalY-tank.getY())<45){patrol++;repath=0;}
        } else if(state==State.ATTACK||state==State.RETREAT) {
            double angle=Math.atan2(rememberY-tank.getY(),rememberX-tank.getX());
            double movement=angle+(state==State.RETREAT?Math.PI:side*Math.PI/2);
            goalX=tank.getX()+Math.cos(movement)*105;goalY=tank.getY()+Math.sin(movement)*105;
            speed*=state==State.ATTACK?difficulty.strafeSpeed:1;
            if(!navigation.clearSegment(tank.getX(),tank.getY(),goalX,goalY)) {
                state=State.REPOSITION;side*=-1;
                goalX=tank.getX()+Math.cos(angle-side*Math.PI/2)*100;
                goalY=tank.getY()+Math.sin(angle-side*Math.PI/2)*100;
            }
        }
        if(Math.hypot(tank.getX()-previousX,tank.getY()-previousY)<dt*speed*.12)stuck+=dt;else stuck=0;
        previousX=tank.getX();previousY=tank.getY();
        if(stuck>.65){repath=0;side*=-1;patrol++;state=State.REPOSITION;stuck=0;path=List.of();avoidance=.8;}
        if(changed)repath=0;
        double tx=goalX,ty=goalY;
        if(!navigation.clearSegment(tank.getX(),tank.getY(),tx,ty)) {
            if(repath<=0){path=navigation.path(tank.getX(),tank.getY(),goalX,goalY);index=0;repath=difficulty.repathSeconds;}
            while(index<path.size()&&Math.hypot(path.get(index).x()-tank.getX(),path.get(index).y()-tank.getY())<8)index++;
            if(index<path.size()){tx=path.get(index).x();ty=path.get(index).y();}
            else {tx=tank.getX();ty=tank.getY();}
        }else {path=List.of();index=0;}
        if(avoidance>0) {
            state=State.REPOSITION;
            double angle=Math.atan2(goalY-tank.getY(),goalX-tank.getX())+side*Math.PI/2;
            tx=tank.getX()+Math.cos(angle)*55;ty=tank.getY()+Math.sin(angle)*55;
            if(!navigation.clearSegment(tank.getX(),tank.getY(),tx,ty)){side*=-1;tx=tank.getX()-Math.cos(angle)*55;ty=tank.getY()-Math.sin(angle)*55;}
        }
        double dx=tx-tank.getX(),dy=ty-tank.getY(),length=Math.hypot(dx,dy);
        if(length>1) {
            double amount=Math.min(length,speed*dt);tank.turnBodyToward(Math.atan2(dy,dx),Math.toRadians(480)*dt);
            world.moveBot(tank,dx/length*amount,dy/length*amount);
        }
        tank.turnTurretToward(aim,Math.toRadians(tank.getType()==TankType.SCOUT?190:150)*dt);
        // Perception must have completed at least one reaction interval before a shot is allowed.
        if(visible&&memory>0&&cooldown<=0&&Math.abs(Math.atan2(Math.sin(aim-tank.getTurretAngle()),Math.cos(aim-tank.getTurretAngle())))<Math.toRadians(9)) {
            world.fireBot(tank,tank.getTurretAngle());cooldown=tank.effectiveCooldown();
        }
    }
    State state(){return state;} double cooldown(){return cooldown;}
}
