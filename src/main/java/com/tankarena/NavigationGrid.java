package com.tankarena;

import java.util.*;

/** Tank-sized four-neighbor A*. Cell and expansion bounds keep each path request predictable. */
final class NavigationGrid {
    static final int CELL=24,MAX_EXPANSIONS=16000;
    record Point(double x,double y) { }
    private final double width,height;
    private final List<Wall> walls;
    private final int columns,rows;
    private final boolean[] open;
    private final List<java.awt.geom.Rectangle2D.Double> blockers=new ArrayList<>();
    private final List<java.awt.geom.Rectangle2D.Double> physicalBlockers=new ArrayList<>();
    private long revision=Long.MIN_VALUE;
    private int builds,requests,lastExpansions;
    private long totalPathNanos,maxPathNanos;
    NavigationGrid(double width,double height,List<Wall> walls) {
        if(!Double.isFinite(width)||!Double.isFinite(height)||width<200||height<200||width>4000||height>4000)
            throw new IllegalArgumentException("Unsupported navigation dimensions");
        this.width=width;this.height=height;this.walls=walls;
        columns=(int)Math.ceil(width/CELL);rows=(int)Math.ceil(height/CELL);open=new boolean[columns*rows];
    }
    boolean refresh() {
        long next=1;for(Wall wall:walls)next=31*next+(wall.isDestroyed()?1:0);
        if(next==revision)return false;
        revision=next;builds++;
        blockers.clear();physicalBlockers.clear();
        for(Wall wall:walls)if(!wall.isDestroyed()) {
            blockers.add(new java.awt.geom.Rectangle2D.Double(
                wall.getX()-Tank.WIDTH/2-3+1e-7,wall.getY()-Tank.HEIGHT/2-3+1e-7,
                wall.getWidth()+Tank.WIDTH+6-2e-7,wall.getHeight()+Tank.HEIGHT+6-2e-7));
            physicalBlockers.add(new java.awt.geom.Rectangle2D.Double(wall.getX()-Tank.WIDTH/2+1e-7,wall.getY()-Tank.HEIGHT/2+1e-7,
                    wall.getWidth()+Tank.WIDTH-2e-7,wall.getHeight()+Tank.HEIGHT-2e-7));
        }
        for(int cell=0;cell<open.length;cell++)open[cell]=clear(point(cell).x,point(cell).y);
        return true;
    }
    boolean clear(double x,double y) {
        double hw=Tank.WIDTH/2+3,hh=Tank.HEIGHT/2+3;
        if(x<hw||y<hh||x>width-hw||y>height-hh)return false;
        for(Wall wall:walls)if(wall.intersects(x-hw,y-hh,x+hw,y+hh))return false;
        return true;
    }
    boolean clearSegment(double x,double y,double tx,double ty) {
        refresh();
        boolean paddedStart=clear(x,y);
        if(!clear(tx,ty)||(!paddedStart&&!physicalClear(x,y)))return false;
        // Sliding can leave a legal tank inside the navigation safety margin. Let it exit
        // using its real hitbox instead of rejecting every reachable grid cell.
        for(var rectangle:paddedStart?blockers:physicalBlockers)if(rectangle.intersectsLine(x,y,tx,ty))return false;
        return true;
    }
    private boolean physicalClear(double x,double y) {
        if(x<Tank.WIDTH/2||y<Tank.HEIGHT/2||x>width-Tank.WIDTH/2||y>height-Tank.HEIGHT/2)return false;
        for(Wall wall:walls)if(wall.intersects(x-Tank.WIDTH/2,y-Tank.HEIGHT/2,x+Tank.WIDTH/2,y+Tank.HEIGHT/2))return false;
        return true;
    }
    List<Point> path(double x,double y,double tx,double ty) {
        long before=System.nanoTime();
        try{return findPath(x,y,tx,ty);}finally{long elapsed=System.nanoTime()-before;totalPathNanos+=elapsed;maxPathNanos=Math.max(maxPathNanos,elapsed);}
    }
    private List<Point> findPath(double x,double y,double tx,double ty) {
        refresh();requests++;lastExpansions=0;
        int start=nearest(x,y,true),goal=nearest(tx,ty,false);
        if(start<0||goal<0)return List.of();
        double[] cost=new double[open.length];Arrays.fill(cost,Double.POSITIVE_INFINITY);cost[start]=0;
        int[] parent=new int[open.length];Arrays.fill(parent,-1);
        boolean[] closed=new boolean[open.length];
        record Entry(int cell,double score,int distance) { }
        // Break equal-f ties toward the goal instead of flooding an entire open district.
        PriorityQueue<Entry> queue=new PriorityQueue<>(Comparator.comparingDouble(Entry::score).thenComparingInt(Entry::distance));
        queue.add(new Entry(start,heuristic(start,goal),heuristic(start,goal)));
        while(!queue.isEmpty()&&lastExpansions<MAX_EXPANSIONS) {
            int cell=queue.remove().cell();if(closed[cell])continue;closed[cell]=true;lastExpansions++;
            if(cell==goal) {
                LinkedList<Point> result=new LinkedList<>();
                for(int n=cell;n!=start;n=parent[n])result.addFirst(point(n));
                if(Math.hypot(point(start).x-x,point(start).y-y)>1)result.addFirst(point(start));
                if(clearSegment(point(goal).x,point(goal).y,tx,ty))result.add(new Point(tx,ty));
                return List.copyOf(result);
            }
            int cx=cell%columns,cy=cell/columns;
            int[] neighbors={cx>0?cell-1:-1,cx<columns-1?cell+1:-1,cy>0?cell-columns:-1,cy<rows-1?cell+columns:-1};
            for(int next:neighbors)if(next>=0&&open[next]&&!closed[next]&&cost[cell]+1<cost[next]) {
                cost[next]=cost[cell]+1;parent[next]=cell;queue.add(new Entry(next,cost[next]+heuristic(next,goal),heuristic(next,goal)));
            }
        }
        return List.of();
    }
    private int nearest(double x,double y,boolean reachable) {
        if(reachable&&!physicalClear(x,y))return -1;
        int nearest=-1;double best=Double.POSITIVE_INFINITY;
        int cx=Math.max(0,Math.min(columns-1,(int)(x/CELL))),cy=Math.max(0,Math.min(rows-1,(int)(y/CELL)));
        for(int radius=0;radius<Math.max(columns,rows);radius++) {
            for(int gy=Math.max(0,cy-radius);gy<=Math.min(rows-1,cy+radius);gy++)
                for(int gx=Math.max(0,cx-radius);gx<=Math.min(columns-1,cx+radius);gx++) {
                    if(radius>0&&Math.abs(gx-cx)!=radius&&Math.abs(gy-cy)!=radius)continue;
                    int cell=gy*columns+gx;if(!open[cell])continue;
                    Point p=point(cell);double distance=Math.hypot(p.x-x,p.y-y);
                    if(distance<best&&(!reachable||clearSegment(x,y,p.x,p.y))){best=distance;nearest=cell;}
                }
            if(nearest>=0 && radius*CELL>best+CELL)return nearest;
        }
        return nearest;
    }
    private Point point(int cell){return new Point(Math.min(width-1,(cell%columns+.5)*CELL),Math.min(height-1,(cell/columns+.5)*CELL));}
    private int heuristic(int from,int to){return Math.abs(from%columns-to%columns)+Math.abs(from/columns-to/columns);}
    int builds(){return builds;} int requests(){return requests;} int lastExpansions(){return lastExpansions;}
    long totalPathNanos(){return totalPathNanos;} long maxPathNanos(){return maxPathNanos;}
}
