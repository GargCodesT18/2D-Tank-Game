package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.image.*;
import javafx.scene.text.Font;
import java.util.*;

/** Bounded presentation-only pools. Observes accepted world state, never changes combat or randomness. */
final class CombatEffects {
    static final int CAPACITY=600,TRACK_CAPACITY=360;
    private static final class Particle {
        double x,y,vx,vy,life,total,size;int kind;Color color;String text;
    }
    private static final class Track {double x,y,angle,life;}
    private record SpriteKey(Color color,int kind) { }
    private static final Map<SpriteKey,Image> SPRITES=new LinkedHashMap<>(24,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<SpriteKey,Image> entry){return size()>24;}
    };
    private final Particle[] pool=new Particle[CAPACITY];
    private final Track[] tracks=new Track[TRACK_CAPACITY];
    private final byte[] smokeDensity=new byte[16384];
    private final double[] x=new double[6],y=new double[6],health=new double[6];
    private final int[] shots=new int[6],pickups=new int[6];
    private final boolean[] alive=new boolean[6];
    private final Random random=new Random(0x71a4eL);
    private double[] wallHealth;
    private GraphicsQuality quality;
    private boolean reduced,shakeEnabled,initialized;
    private int cursor,trackCursor;
    private double time,shake;
    private double regenerationEmission;
    CombatEffects(GraphicsQuality quality,boolean reduced,boolean shakeEnabled) {
        this.quality=quality;this.reduced=reduced;this.shakeEnabled=shakeEnabled;
        for(int i=0;i<pool.length;i++)pool[i]=new Particle();for(int i=0;i<tracks.length;i++)tracks[i]=new Track();
    }
    void configure(GraphicsQuality quality,boolean reduced,boolean shake){
        this.quality=quality;this.reduced=reduced;shakeEnabled=shake;
        for(int i=quality.particles;i<pool.length;i++)pool[i].life=0;
        for(int i=quality.tracks;i<tracks.length;i++)tracks[i].life=0;
    }
    void update(GameWorld world,double dt) {
        time+=dt;shake=Math.max(0,shake-dt*16);
        regenerationEmission-=dt;boolean emitRegeneration=regenerationEmission<=0;
        if(emitRegeneration)regenerationEmission=.35;
        for(Particle p:pool)if(p.life>0){p.life-=dt;p.x+=p.vx*dt;p.y+=p.vy*dt;p.vx*=Math.exp(-dt*2);p.vy*=Math.exp(-dt*2);}
        for(Track track:tracks)track.life=Math.max(0,track.life-dt);
        List<Wall> walls=world.visualWalls();
        if(wallHealth==null||wallHealth.length!=walls.size()){wallHealth=new double[walls.size()];for(int i=0;i<walls.size();i++)wallHealth[i]=walls.get(i).getHealth();}
        for(int slot=0;slot<6;slot++) {
            Tank tank=world.getTank(slot);if(tank==null||!world.isSlotActive(slot))continue;
            if(tank.isAlive()&&tank.isRegenerating()&&emitRegeneration)burst(tank.getX(),tank.getY(),reduced?4:8,Color.web("#83e6a3"),2);
            if(initialized) {
                if(tank.getHealth()<health[slot]){
                    burst(tank.getX(),tank.getY(),12,Color.web("#ffbd60"),0);damage(tank.getX(),tank.getY()-30,health[slot]-tank.getHealth());shake=Math.max(shake,1.8);
                }
                if(alive[slot]&&!tank.isAlive()){burst(tank.getX(),tank.getY(),55,Color.web("#ffad4a"),0);burst(tank.getX(),tank.getY(),16,Color.web("#4f5752"),1);shake=Math.max(shake,4);}
                if(world.getPlayerShotsFired(slot)>shots[slot]){
                    double angle=tank.getTurretAngle(),mx=tank.getX()+Math.cos(angle)*tank.getType().getBarrelLength(),my=tank.getY()+Math.sin(angle)*tank.getType().getBarrelLength();
                    burst(mx,my,8,Color.web("#ffe1a0"),0);burst(mx,my,3,Color.web("#c7c5a7"),1);if(slot==0)shake=Math.max(shake,.75);
                }
                if(world.getPlayerPowerUpsCollected(slot)>pickups[slot])burst(tank.getX(),tank.getY(),24,Color.web("#91dfb1"),2);
                if(tank.isAlive()&&Math.hypot(tank.getX()-x[slot],tank.getY()-y[slot])>7) {
                    Track mark=tracks[trackCursor++%quality.tracks];mark.x=tank.getX();mark.y=tank.getY();mark.angle=tank.getBodyAngle();mark.life=10;
                    x[slot]=tank.getX();y[slot]=tank.getY();
                }
            } else {x[slot]=tank.getX();y[slot]=tank.getY();}
            health[slot]=tank.getHealth();alive[slot]=tank.isAlive();shots[slot]=world.getPlayerShotsFired(slot);pickups[slot]=world.getPlayerPowerUpsCollected(slot);
        }
        for(int i=0;i<walls.size();i++) {
            Wall wall=walls.get(i);
            if(initialized&&wall.getHealth()<wallHealth[i]){
                boolean destroyed=wall.isDestroyed();burst(wall.getX()+wall.getWidth()/2,wall.getY()+wall.getHeight()/2,destroyed?35:7,Color.web("#d7c298"),destroyed?1:0);
            }wallHealth[i]=wall.getHealth();
        }
        initialized=true;
    }
    void burst(double x,double y,int count,Color color,int kind) {
        count=Math.max(0,Math.min(reduced?count/4:count,quality.particles));
        for(int i=0;i<count;i++) {
            Particle p=pool[cursor++%quality.particles];double angle=random.nextDouble()*Math.PI*2,speed=kind==1?random.nextDouble()*20:30+random.nextDouble()*110;
            p.x=x;p.y=y;p.vx=Math.cos(angle)*speed;p.vy=Math.sin(angle)*speed-(kind==1?12:0);
            p.life=p.total=kind==1?.8+random.nextDouble():.22+random.nextDouble()*.42;p.kind=kind;p.size=kind==1?4+random.nextDouble()*8:1+random.nextDouble()*3;p.color=color;p.text=null;
        }
    }
    private void damage(double x,double y,double value) {
        Particle p=pool[cursor++%quality.particles];p.x=x;p.y=y;p.vx=0;p.vy=reduced?0:-24;p.life=p.total=.75;p.kind=3;p.size=12;p.color=Color.web("#ffe8bc");p.text="−"+(int)Math.ceil(value);
    }
    void renderGround(GraphicsContext g,double vx,double vy,double w,double h) {
        g.save();g.setFill(Color.rgb(24,29,22,.22));
        for(Track t:tracks)if(t.life>0&&inside(t.x,t.y,vx,vy,w,h)) {
            g.save();g.translate(t.x,t.y);g.rotate(Math.toDegrees(t.angle));g.setGlobalAlpha(t.life/10*.6);
            g.fillRect(-5,-21,10,5);g.fillRect(-5,16,10,5);g.restore();
        }g.restore();
    }
    void render(GraphicsContext g,double vx,double vy,double w,double h) {
        g.save();g.setFont(Font.font("Segoe UI",12));
        Arrays.fill(smokeDensity,(byte)0);int columns=(int)Math.ceil((w+140)/20);
        for(Particle p:pool)if(p.life>0&&inside(p.x,p.y,vx,vy,w,h)) {
            if(p.kind==1) {
                int cell=(int)((p.y-vy+70)/20)*columns+(int)((p.x-vx+70)/20);
                if(cell>=0&&cell<smokeDensity.length) {if(smokeDensity[cell]>=2)continue;smokeDensity[cell]++;}
            }
            double alpha=Math.min(1,p.life/p.total);g.setGlobalAlpha(alpha);g.setFill(p.color);
            if(p.kind==3){g.fillText(p.text,p.x,p.y);continue;}
            Image sprite=SPRITES.computeIfAbsent(new SpriteKey(p.color,p.kind),CombatEffects::sprite);
            if(p.kind==1){double r=p.size+(1-alpha)*12;g.setGlobalAlpha(alpha*.45);g.drawImage(sprite,p.x-r,p.y-r,r*2,r*2);}
            else if(p.kind==2){g.drawImage(sprite,p.x-4,p.y-4,8,8);}
            else{g.save();g.translate(p.x,p.y);g.rotate(Math.toDegrees(Math.atan2(p.vy,p.vx)));g.drawImage(sprite,-p.size*3,-p.size,p.size*6,p.size*2);g.restore();}
        }g.restore();
    }
    double shakeX(){return shakeEnabled&&!reduced?Math.sin(time*83)*shake:0;}
    double shakeY(){return shakeEnabled&&!reduced?Math.cos(time*97)*shake*.6:0;}
    int activeCount(){int count=0;for(Particle p:pool)if(p.life>0)count++;return count;}
    int activeTracks(){int count=0;for(Track t:tracks)if(t.life>0)count++;return count;}
    private static boolean inside(double x,double y,double vx,double vy,double w,double h){return x>vx-70&&y>vy-70&&x<vx+w+70&&y<vy+h+70;}
    private static Image sprite(SpriteKey key) {
        WritableImage image=new WritableImage(32,32);PixelWriter pixels=image.getPixelWriter();
        for(int y=0;y<32;y++)for(int x=0;x<32;x++) {
            double r=Math.hypot((x-15.5)/15.5,(y-15.5)/15.5);
            double alpha=key.kind==2?Math.max(0,1-Math.abs(r-.73)*10):Math.pow(Math.max(0,1-r),key.kind==1?1.1:.6);
            pixels.setColor(x,y,new Color(key.color.getRed(),key.color.getGreen(),key.color.getBlue(),alpha));
        }return image;
    }
}
