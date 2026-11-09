package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.*;
import javafx.scene.paint.Color;
import java.util.*;

/** Seamless original material tiles. Noise is periodic and deterministic, with no downloaded artwork. */
final class BattlefieldArtwork {
    private static final Map<ArenaMap,Image> TERRAIN=new EnumMap<>(ArenaMap.class);
    private static final Map<ArenaMap,Image> STONE=new EnumMap<>(ArenaMap.class);
    private static final int CHUNK=512;
    private record GroundKey(ArenaMap map,int x,int y) { }
    private static final Map<GroundKey,Image> GROUND=new LinkedHashMap<>(32,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<GroundKey,Image> entry){return size()>32;}
    };
    private record WallKey(ArenaMap map,double width,double height,boolean crate,boolean destroyed,boolean damaged) { }
    private static final Map<WallKey,Image> WALLS=new LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(Map.Entry<WallKey,Image> entry){return size()>128;}
    };
    private static Image terrain(ArenaMap map){return TERRAIN.computeIfAbsent(map,m->texture(m,false));}
    static void ground(GraphicsContext g,ArenaMap map,double x,double y,double width,double height) {
        for(int py=Math.max(0,(int)(y/CHUNK)*CHUNK);py<Math.min(map.getHeight(),y+height);py+=CHUNK)
            for(int px=Math.max(0,(int)(x/CHUNK)*CHUNK);px<Math.min(map.getWidth(),x+width);px+=CHUNK) {
                GroundKey key=new GroundKey(map,px,py);
                Image image=GROUND.computeIfAbsent(key,k->{
                    double w=Math.min(CHUNK,map.getWidth()-k.x),h=Math.min(CHUNK,map.getHeight()-k.y);
                    javafx.scene.canvas.Canvas canvas=new javafx.scene.canvas.Canvas(w,h);
                    GraphicsContext layer=canvas.getGraphicsContext2D();layer.translate(-k.x,-k.y);
                    paintGround(layer,map,k.x,k.y,w,h);return snapshot(canvas);
                });g.drawImage(image,px,py);
            }
    }
    private static void paintGround(GraphicsContext g,ArenaMap map,double x,double y,double width,double height) {
        Image tile=terrain(map);
        for(int ty=(int)Math.floor(y/128)*128;ty<y+height;ty+=128)
            for(int tx=(int)Math.floor(x/128)*128;tx<x+width;tx+=128)g.drawImage(tile,tx,ty);
        double w=map.getWidth(),h=map.getHeight();
        boolean desert=map==ArenaMap.DESERT_OUTPOST,urban=map==ArenaMap.URBAN_RUINS,industrial=map==ArenaMap.INDUSTRIAL_WARZONE;
        g.setFill(urban?Color.rgb(38,43,45,.78):industrial?Color.rgb(77,73,61,.4):desert?Color.rgb(184,150,94,.35):Color.rgb(125,108,71,.28));
        // Broad worn lanes are ground paint only; every blocker is still a Wall.
        g.fillRect(0,h*.46,w,h*.11);g.fillRect(w*.47,0,w*.06,h);
        if(map.isLargeArena()) {
            g.setFill(urban?Color.rgb(32,39,42,.68):desert?Color.rgb(204,171,112,.26):Color.rgb(64,65,59,.45));
            for(double fraction:new double[]{.31,.69})g.fillRect(w*fraction-52,0,104,h);
            for(double fraction:new double[]{.37,.63})g.fillRect(0,h*fraction-52,w,104);
            g.setFill(Color.rgb(221,210,155,.32));g.setFont(javafx.scene.text.Font.font("Consolas",24));
            g.fillText(industrial?"CENTRAL LOADING":desert?"OUTPOST SECTOR":"CIVIC PLAZA",w/2-110,h/2+42);
        }
        if(urban) {
            g.setStroke(Color.rgb(223,211,146,.4));g.setLineDashes(15,20);g.setLineWidth(2);
            g.strokeLine(0,h*.515,w,h*.515);g.strokeLine(w*.5,0,w*.5,h);g.setLineDashes();
        }
        for(int i=0;i<85;i++) {
            double px=24+(i*367%997)/997.0*(w-48),py=24+(i*193%991)/991.0*(h-48);
            if(px<x-12||py<y-12||px>x+width+12||py>y+height+12)continue;
            if(!urban&&!industrial) {
                g.setStroke(desert?Color.rgb(226,193,126,.27):Color.rgb(157,181,83,.30));g.setLineWidth(1);
                for(int k=0;k<4;k++)g.strokeLine(px+k*2,py+3,px+k*2-2,py-3-k%2*2);
            } else {
                g.setStroke(Color.rgb(4,13,12,.17));g.strokeLine(px,py,px+9,py+2);g.strokeLine(px+9,py+2,px+11,py+8);
            }
        }
        // Small edge foliage/pebbles are deliberately outside playable lanes and have no collision.
        for(int i=0;i<26;i++) {
            double px=15+(i*71%(int)(w-30)),py=i%2==0?13:h-13;
            if(px<x-16||px>x+width+16||py<y-16||py>y+height+16)continue;
            g.setFill(Color.rgb(0,0,0,.20));g.fillOval(px-6,py-2,17,12);
            g.setFill(desert?Color.web("#958571"):urban?Color.web("#68716c"):Color.web("#3e6236"));g.fillOval(px-7,py-7,15,11);
            g.setFill(desert?Color.web("#b6a28a"):urban?Color.web("#858b7e"):Color.web("#6b8845"));g.fillOval(px-5,py-7,9,6);
        }
    }
    static void wall(GraphicsContext g,Wall wall,ArenaMap map) {
        WallKey key=new WallKey(map,wall.getWidth(),wall.getHeight(),wall.isDestructible(),wall.isDestroyed(),wall.getHealth()<60);
        Image image=WALLS.computeIfAbsent(key,k->{
            javafx.scene.canvas.Canvas canvas=new javafx.scene.canvas.Canvas(k.width+20,k.height+20);
            GraphicsContext layer=canvas.getGraphicsContext2D();layer.translate(10-wall.getX(),10-wall.getY());paintWall(layer,wall,map);
            return snapshot(canvas);
        });
        g.drawImage(image,wall.getX()-10,wall.getY()-10);
    }
    private static void paintWall(GraphicsContext g,Wall wall,ArenaMap map) {
        double x=wall.getX(),y=wall.getY(),w=wall.getWidth(),h=wall.getHeight();
        if(wall.isDestroyed()) {
            g.setFill(Color.rgb(28,24,19,.36));g.fillOval(x-2,y-2,w+4,h+4);
            for(int i=0;i<12;i++){double px=x+4+(i*17%(int)Math.max(1,w-8)),py=y+3+(i*23%(int)Math.max(1,h-6));g.setFill(i%2==0?Color.web("#927853"):Color.web("#5d5543"));g.fillPolygon(new double[]{px,px+6,px+9,px+2},new double[]{py,py-3,py+3,py+6},4);}
            return;
        }
        g.setFill(Color.rgb(0,0,0,.26));g.fillRoundRect(x+6,y+8,w+3,h+3,4,4);
        g.setFill(Color.rgb(0,0,0,.24));g.fillRect(x+2,y+h,w,h*.08+3);
        g.save();g.beginPath();g.rect(x,y,w,h);g.clip();
        if(wall.isDestructible()) {
            g.setFill(Color.web("#947345"));g.fillRect(x,y,w,h);
            for(double py=y;py<y+h;py+=14){g.setFill(Color.rgb(38,28,19,.25));g.fillRect(x,py,w,2);}
            g.setStroke(Color.web("#c4a16b"));g.setLineWidth(3);g.strokeRect(x+5,y+5,w-10,h-10);g.strokeLine(x+5,y+5,x+w-5,y+h-5);g.strokeLine(x+w-5,y+5,x+5,y+h-5);
        } else if(map==ArenaMap.INDUSTRIAL_WARZONE&&w>=280&&h>=140) {
            g.setFill(Color.web("#727e78"));g.fillRect(x,y,w,h);
            for(double py=y+12;py<y+h;py+=18){g.setStroke(Color.rgb(24,37,34,.5));g.strokeLine(x+6,py,x+w-6,py);}
            g.setFill(Color.web("#394d50"));g.fillRect(x+w*.24,y+18,w*.52,27);
            g.setStroke(Color.web("#b0b9a6"));g.setLineWidth(3);g.strokeRect(x+8,y+8,w-16,h-16);
            g.setFill(Color.rgb(10,20,22,.3));g.fillRect(x+w*.12,y+h*.7,55,24);g.fillRect(x+w*.65,y+h*.7,55,24);
        } else if(map==ArenaMap.DESERT_OUTPOST) {
            g.setFill(Color.web("#88745b"));g.fillRect(x,y,w,h);
            if(w>=220&&h>=140) {
                g.setFill(Color.web("#b5a282"));g.fillRect(x+5,y+5,w-10,h-10);
                g.setStroke(Color.web("#6b6756"));g.setLineWidth(4);g.strokeRect(x+12,y+12,w-24,h-24);
                g.setFill(Color.web("#53655e"));g.fillRect(x+w*.25,y+h*.3,w*.5,h*.4);
            }else {
                g.setFill(Color.web("#b39c79"));g.fillPolygon(new double[]{x+2,x+w*.3,x+w-3,x+w*.85,x+w*.2},new double[]{y+h*.4,y+2,y+h*.2,y+h-2,y+h*.8},5);
                g.setStroke(Color.web("#685845"));g.setLineWidth(3);g.strokeLine(x+w*.3,y+8,x+w*.5,y+h*.55);g.strokeLine(x+w*.5,y+h*.55,x+w-8,y+h*.72);
            }
        } else if(map==ArenaMap.URBAN_RUINS&&w>=180&&h>=160) {
            g.setFill(Color.web("#777e78"));g.fillRect(x,y,w,h);
            g.setStroke(Color.web("#b5b8a4"));g.setLineWidth(6);g.strokeRect(x+8,y+8,w-16,h-16);
            g.setFill(Color.web("#49575a"));g.fillRect(x+26,y+28,w-52,h-56);
            for(double px=x+35;px<x+w-30;px+=48){g.setFill(Color.web("#98aaa0"));g.fillRect(px,y+36,25,12);g.fillRect(px,y+h-47,25,12);}
            g.setStroke(Color.web("#232e2e"));g.setLineWidth(4);g.strokeLine(x+12,y+h*.6,x+w*.4,y+h*.5);g.strokeLine(x+w*.4,y+h*.5,x+w*.6,y+h-9);
            g.setFill(Color.web("#92958a"));g.fillPolygon(new double[]{x+w-38,x+w-14,x+w-23},new double[]{y+h-20,y+h-18,y+h-44},3);
        } else if(map==ArenaMap.INDUSTRIAL_WARZONE) {
            g.setFill(Color.web("#577b7c"));g.fillRect(x,y,w,h);
            for(double px=x+5;px<x+w;px+=12){g.setStroke(Color.rgb(9,29,31,.6));g.strokeLine(px,y+4,px,y+h-4);g.setStroke(Color.rgb(162,194,176,.5));g.strokeLine(px+2,y+4,px+2,y+h-4);}
            g.setFill(Color.web("#c3af66"));g.fillRect(x+4,y+4,5,Math.min(h-8,22));
        } else {
            Image texture=STONE.computeIfAbsent(map,m->texture(m,true));
            for(double py=y;py<y+h;py+=64)for(double px=x;px<x+w;px+=64)g.drawImage(texture,px,py,64,64);
            g.setStroke(Color.rgb(28,31,27,.65));g.setLineWidth(2);
            for(double py=y+20;py<y+h;py+=22){g.strokeLine(x,py,x+w,py);int row=(int)((py-y)/22);for(double px=x+row%2*23+24;px<x+w;px+=46)g.strokeLine(px,py-20,px,py);}
        }
        g.setStroke(Color.rgb(229,226,186,.42));g.setLineWidth(2);g.strokeLine(x+1,y+1,x+w-1,y+1);g.strokeLine(x+1,y+1,x+1,y+h-1);
        g.setStroke(Color.rgb(10,18,15,.7));g.strokeLine(x+w-1,y+1,x+w-1,y+h-1);g.strokeLine(x+1,y+h-1,x+w-1,y+h-1);
        if(wall.isDestructible()&&wall.getHealth()<60){g.setStroke(Color.web("#302719"));g.setLineWidth(2);g.strokeLine(x+w*.2,y+3,x+w*.42,y+h*.52);g.strokeLine(x+w*.42,y+h*.52,x+w*.7,y+h-3);}
        g.restore();
    }
    private static Image texture(ArenaMap map,boolean stone) {
        WritableImage image=new WritableImage(128,128);PixelWriter pixels=image.getPixelWriter();
        Color base=stone?(map==ArenaMap.DESERT_OUTPOST?Color.web("#a58c68"):Color.web("#8b9282")):
                switch(map){case DESERT_OUTPOST->Color.web("#b39c64");case URBAN_RUINS->Color.web("#626c61");case INDUSTRIAL_WARZONE->Color.web("#6c745b");case FORTRESS->Color.web("#547345");default->Color.web("#608249");};
        for(int y=0;y<128;y++)for(int x=0;x<128;x++) {
            long hash=x*0x9e3779b9L+y*0x85ebca6bL;hash=(hash^(hash>>>16))*0x45d9f3bL;hash=(hash^(hash>>>16))*0x45d9f3bL;hash^=hash>>>16;
            double grain=((hash&255)/255.0-.5)*(stone?.13:.16);
            double cloud=Math.sin(x*Math.PI/32)*Math.cos(y*Math.PI/32)*.025;
            pixels.setColor(x,y,new Color(clamp(base.getRed()+grain+cloud),clamp(base.getGreen()+grain+cloud),clamp(base.getBlue()+grain+cloud),1));
        }
        return image;
    }
    private static double clamp(double n){return Math.max(0,Math.min(1,n));}
    private static Image snapshot(javafx.scene.canvas.Canvas canvas) {
        javafx.scene.SnapshotParameters parameters=new javafx.scene.SnapshotParameters();parameters.setFill(Color.TRANSPARENT);
        return canvas.snapshot(parameters,null);
    }
    private BattlefieldArtwork() { }
}
