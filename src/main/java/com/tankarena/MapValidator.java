package com.tankarena;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Conservative tank-sized navigation grid, including destructible cover before it is destroyed. */
final class MapValidator {
    static final double MIN_SEPARATION = 160;
    private static final int STEP = 10;

    static List<String> validate(ArenaMap map) {
        List<Wall> walls=map.createWalls();
        List<String> errors=new ArrayList<>(validate(map.getWidth(), map.getHeight(), walls, spawns(map), map.isLargeArena()?900:MIN_SEPARATION));
        if(map.isLargeArena())for(int slot=0;slot<GameRoom.MAX_PLAYERS;slot++) {
            double x=map.getSpawnX(slot),y=map.getSpawnY(slot);
            if(coverDistance(x,y,walls)>360)errors.add("Spawn "+slot+" lacks nearby tactical cover");
            int routes=0;
            for(double[] direction:new double[][]{{120,0},{-120,0},{0,120},{0,-120}}) {
                boolean valid=true;
                for(int n=1;n<=12;n++)if(!clear(x+direction[0]*n/12,y+direction[1]*n/12,map.getWidth(),map.getHeight(),walls))valid=false;
                if(valid)routes++;
            }
            if(routes<3)errors.add("Spawn "+slot+" lacks three extended escape routes");
        }
        return List.copyOf(errors);
    }

    static double coverDistance(double x,double y,List<Wall> walls) {
        double nearest=Double.POSITIVE_INFINITY;
        for(Wall wall:walls)if(!wall.isDestroyed()) {
            double dx=Math.max(wall.getX()-x,Math.max(0,x-wall.getX()-wall.getWidth()));
            double dy=Math.max(wall.getY()-y,Math.max(0,y-wall.getY()-wall.getHeight()));
            nearest=Math.min(nearest,Math.hypot(dx,dy));
        }
        return nearest;
    }

    static double[][] spawns(ArenaMap map) {
        double[][] points = new double[GameRoom.MAX_PLAYERS][2];
        for (int i=0; i<points.length; i++) { points[i][0]=map.getSpawnX(i); points[i][1]=map.getSpawnY(i); }
        return points;
    }

    static List<String> validate(double width, double height, List<Wall> walls, double[][] spawns, double minimum) {
        List<String> errors = new ArrayList<>();
        if (!Double.isFinite(width) || !Double.isFinite(height) || width < 200 || height < 200
                || width > 10000 || height > 10000) return List.of("Invalid map dimensions");
        if(walls==null || walls.size()>1024 || spawns==null || spawns.length<2 || spawns.length>GameRoom.MAX_PLAYERS
                || !Double.isFinite(minimum) || minimum<MIN_SEPARATION)return List.of("Invalid map geometry");
        for(double[] spawn:spawns)if(spawn==null || spawn.length!=2)return List.of("Invalid spawn geometry");
        for (Wall wall : walls) {
            if (wall==null || !wall.withinBounds(width,height)) errors.add("Invalid wall geometry");
        }
        if(!errors.isEmpty())return List.copyOf(errors);
        int cols=(int)(width/STEP)+1, rows=(int)(height/STEP)+1;
        boolean[] open = new boolean[cols*rows];
        for (int y=0;y<rows;y++) for (int x=0;x<cols;x++) open[y*cols+x]=clear(x*STEP,y*STEP,width,height,walls);
        int[] region = new int[open.length];
        int id=0;
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int cell=0;cell<open.length;cell++) {
            if (!open[cell] || region[cell]!=0) continue;
            region[cell]=++id; queue.add(cell);
            while (!queue.isEmpty()) {
                int n=queue.remove(); int x=n%cols, y=n/cols;
                int[] neighbors={x>0?n-1:-1,x<cols-1?n+1:-1,y>0?n-cols:-1,y<rows-1?n+cols:-1};
                for(int next:neighbors) if(next>=0 && open[next] && region[next]==0) {region[next]=id;queue.add(next);}
            }
        }
        int centralRegion=0;
        double nearest=Double.POSITIVE_INFINITY;
        for(int cell=0;cell<open.length;cell++) if(open[cell]) {
            double distance=Math.hypot(cell%cols*STEP-width/2,cell/cols*STEP-height/2);
            if(distance<nearest){nearest=distance;centralRegion=region[cell];}
        }
        for(int i=0;i<spawns.length;i++) {
            double x=spawns[i][0], y=spawns[i][1];
            if (!Double.isFinite(x) || !Double.isFinite(y) || !clear(x,y,width,height,walls)) {
                errors.add("Spawn "+i+" outside battlefield or overlapping cover"); continue;
            }
            for(int j=0;j<i;j++) if(Math.hypot(x-spawns[j][0],y-spawns[j][1])<minimum)
                errors.add("Spawn separation "+j+"/"+i);
            int cell=(int)Math.round(y/STEP)*cols+(int)Math.round(x/STEP);
            if(region[cell]==0 || region[cell]!=centralRegion) errors.add("Spawn "+i+" disconnected from battlefield");
            int exits=0;
            double[][] directions={{60,0},{-60,0},{0,60},{0,-60}};
            for(double[] d:directions) {
                boolean valid=true;
                for(int step=1;step<=6;step++) if(!clear(x+d[0]*step/6,y+d[1]*step/6,width,height,walls)) valid=false;
                if(valid) exits++;
            }
            if(exits<2) errors.add("Spawn "+i+" lacks two clear initial routes");
        }
        return List.copyOf(errors);
    }

    private static boolean clear(double x,double y,double width,double height,List<Wall> walls) {
        double hw=Tank.WIDTH/2+4, hh=Tank.HEIGHT/2+4;
        if(x<hw || y<hh || x>width-hw || y>height-hh) return false;
        for(Wall wall:walls) if(wall.intersects(x-hw,y-hh,x+hw,y+hh)) return false;
        return true;
    }
    private MapValidator() { }
}
