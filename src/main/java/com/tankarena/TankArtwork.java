package com.tankarena;

import javafx.scene.canvas.*;
import javafx.scene.image.*;
import javafx.scene.paint.*;
import java.util.*;

/** Original layered artwork rasterized once per class/livery. Never used by collision or combat. */
final class TankArtwork {
    private record Key(TankType type,Color color) { }
    private record Layers(Image hull,Image turret) { }
    private static final Map<Key,Layers> CACHE=new LinkedHashMap<>(32,.75f,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Key,Layers> entry){return size()>32;}
    };
    static void draw(GraphicsContext g,TankType type,Color color,double x,double y,double hullAngle,double turretAngle,
                     double recoil,double hit,double health,double phase) {
        Layers layers=CACHE.computeIfAbsent(new Key(type,color),TankArtwork::create);
        g.save();g.translate(x,y);
        g.setFill(Color.rgb(0,0,0,.13));g.fillOval(-34,-21,72,51);
        g.setFill(Color.rgb(0,0,0,.24));g.fillOval(-27,-16,58,40);
        g.rotate(Math.toDegrees(hullAngle));
        g.drawImage(layers.hull,-48,-40,96,80);
        // Tread motion is a small overlay; the expensive armor/shading is cached.
        g.setStroke(Color.rgb(183,180,151,.40));g.setLineWidth(1);
        for(int i=-23;i<25;i+=6){double at=i+(phase%6);g.strokeLine(at,-21,at,-15);g.strokeLine(at,15,at,21);}
        if(health<.55) {
            g.setFill(Color.rgb(13,16,16,.55));g.fillOval(-17,-7,13,8);g.fillOval(10,4,9,7);
            g.setStroke(Color.rgb(245,209,159,.5));g.strokeLine(-8,5,6,10);g.strokeLine(3,-10,13,-7);
        }
        if(hit>0){g.setGlobalAlpha(Math.min(.7,hit*4));g.setFill(Color.web("#fff0cd"));g.fillRoundRect(-22,-13,44,26,7,7);g.setGlobalAlpha(1);}
        g.restore();
        g.save();g.translate(x,y);g.rotate(Math.toDegrees(turretAngle));
        g.translate(-recoil*5,0);g.drawImage(layers.turret,-48,-40,96,80);g.restore();
    }
    static void preview(GraphicsContext g,TankType type,Color color,double x,double y,double scale) {
        g.save();g.translate(x,y);g.scale(scale,scale);draw(g,type,color,0,0,-.30,-.12,0,0,1,0);g.restore();
    }
    private static Layers create(Key key) {
        Canvas hull=new Canvas(192,160);GraphicsContext g=hull.getGraphicsContext2D();g.scale(2,2);g.translate(48,40);
        Color paint=key.color.interpolate(Color.web("#59645a"),.38);
        for(int sign:new int[]{-1,1}) {
            double y=sign<0?-23:14;
            g.setFill(Color.web("#101918"));g.fillRoundRect(-28,y,56,10,5,5);
            g.setFill(Color.web("#3e4640"));g.fillRoundRect(-26,y+1,52,7,3,3);
            for(int i=-23;i<=23;i+=6){g.setFill(Color.web("#70766a"));g.fillRect(i,y+1,2,7);}
        }
        g.setFill(new LinearGradient(0,-18,0,18,false,CycleMethod.NO_CYCLE,new Stop(0,paint.brighter()),new Stop(.5,paint),new Stop(1,paint.darker().darker())));
        double[] hx={-25,-25,17,26,26,17},hy={-13,13,17,10,-10,-17};g.fillPolygon(hx,hy,6);
        g.setStroke(Color.rgb(228,230,203,.50));g.setLineWidth(.8);g.strokePolygon(hx,hy,6);
        g.setFill(Color.rgb(15,26,24,.50));g.fillRoundRect(-22,-11,16,22,2,2);
        for(int i=-20;i<-6;i+=3){g.setStroke(Color.web("#899083"));g.strokeLine(i,-8,i,8);}
        g.setFill(paint.brighter());g.fillPolygon(new double[]{8,20,24,14},new double[]{-12,-12,-7,-7},4);
        g.fillPolygon(new double[]{8,20,24,14},new double[]{12,12,7,7},4);
        g.setFill(key.color.brighter());g.fillRect(-3,-15,5,30);
        g.setFill(Color.web("#14201b"));g.fillOval(-18,-13,4,4);g.fillOval(-18,9,4,4);
        for(int px:new int[]{-21,18})for(int py:new int[]{-11,11}){g.setFill(Color.web("#c4c8ad"));g.fillOval(px,py,2,2);}
        if(key.type==TankType.GUARDIAN){g.setStroke(paint.brighter());g.setLineWidth(3);g.strokeLine(5,-19,24,-13);g.strokeLine(5,19,24,13);}
        if(key.type==TankType.SCOUT){g.setFill(Color.web("#bce1cd"));g.fillRect(22,-7,3,4);g.fillRect(22,3,3,4);}
        Canvas turret=new Canvas(192,160);g=turret.getGraphicsContext2D();g.scale(2,2);g.translate(48,40);
        g.setFill(Color.rgb(0,0,0,.3));g.fillOval(-12,-8,28,23);
        double barrel=key.type.getBarrelLength();
        g.setFill(new LinearGradient(0,-4,0,4,false,CycleMethod.NO_CYCLE,new Stop(0,Color.web("#b5bba9")),new Stop(.45,paint.brighter()),new Stop(1,Color.web("#28342e"))));
        g.fillRoundRect(7,-3.5,barrel-5,7,2,2);g.setFill(Color.web("#17211f"));g.fillRoundRect(barrel-3,-5,6,10,2,2);
        g.setFill(Color.web("#bbc7b1"));g.fillRect(barrel-3,-4,2,8);
        double back=key.type==TankType.SCOUT?-10:-15;
        g.setFill(new LinearGradient(0,-12,0,12,false,CycleMethod.NO_CYCLE,new Stop(0,paint.brighter().brighter()),new Stop(.4,paint),new Stop(1,paint.darker())));
        g.fillPolygon(new double[]{back,back+2,7,14,14,7,back+2},new double[]{-6,-11,-11,-5,5,11,11},7);
        g.setStroke(Color.rgb(230,231,203,.55));g.setLineWidth(.8);g.strokeRoundRect(back+2,-10,24,20,5,5);
        g.setFill(paint.darker());g.fillOval(-9,-7,12,12);g.setStroke(paint.brighter());g.strokeOval(-9,-7,12,12);
        g.setFill(key.color.brighter());g.fillRect(3,-6,3,11);
        g.setStroke(Color.web("#12201d"));g.setLineWidth(1);g.strokeLine(-8,-9,-17,-23);
        if(key.type==TankType.SNIPER){g.setFill(Color.web("#66d0bf"));g.fillRoundRect(3,-9,13,3,1,1);}
        if(key.type==TankType.ASSAULT){g.setFill(Color.web("#dce6c9"));g.fillPolygon(new double[]{-3,-1,1,4,1,2,-1,-3,-2,-5},new double[]{-5,-2,-4,-3,0,3,2,4,0,-1},10);}
        return new Layers(snapshot(hull),snapshot(turret));
    }
    private static Image snapshot(Canvas canvas) {
        javafx.scene.SnapshotParameters params=new javafx.scene.SnapshotParameters();params.setFill(Color.TRANSPARENT);
        return canvas.snapshot(params,null);
    }
    static int cacheSize(){return CACHE.size();}
    private TankArtwork() { }
}
