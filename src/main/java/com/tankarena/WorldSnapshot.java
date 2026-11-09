package com.tankarena;

import java.util.ArrayList;
import java.util.List;

/** Parse and validate a complete packet before changing any client presentation state. */
record WorldSnapshot(double elapsed, double[][] tanks, List<Projectile> bullets, double[] walls,
                     List<Pickup> pickups, double[] legacyStats, double[] cooldowns,
                     double[][] stats, double protection, boolean over, int winner) {
    record Projectile(int owner, double x, double y, double angle, double damage) { }
    record Pickup(PowerUpType type, double x, double y) { }

    static WorldSnapshot parse(String message) {
        if(message==null || message.length()>65536)throw new IllegalArgumentException("Invalid snapshot length");
        String[] f=message.split("\\|",-1);
        if(!f[0].equals("STATE") || (f.length!=11 && f.length!=13 && f.length!=17))throw new IllegalArgumentException("Unknown snapshot format");
        int slots=f.length==17?GameRoom.MAX_PLAYERS:f.length==13?4:2;
        double elapsed=nonnegative(f[1]);double[][] tanks=new double[slots][];
        for(int i=0;i<slots;i++) {
            if(f[2+i].equals("NONE"))continue;
            tanks[i]=numbers(f[2+i],5+PowerUpType.values().length);
            for(int j=4;j<tanks[i].length;j++)if(tanks[i][j]<0)throw new IllegalArgumentException("Negative tank state");
        }
        List<Projectile> bullets=new ArrayList<>();
        if(!f[slots+2].isEmpty())for(String entry:f[slots+2].split(";")) {
            String[] v=entry.split(",",-1);if(v.length!=5)throw new IllegalArgumentException("Invalid projectile");
            int owner=Integer.parseInt(v[0]);if(owner<1 || owner>slots || tanks[owner-1]==null)throw new IllegalArgumentException("Invalid owner");
            bullets.add(new Projectile(owner,finite(v[1]),finite(v[2]),finite(v[3]),nonnegative(v[4])));
        }
        String[] wallEntries=f[slots+3].isEmpty()?new String[0]:f[slots+3].split(",",-1);
        double[] walls=new double[wallEntries.length];
        for(int i=0;i<walls.length;i++){walls[i]=Double.parseDouble(wallEntries[i]);if(Double.isNaN(walls[i]) || walls[i]<0)throw new IllegalArgumentException("Invalid wall health");}
        List<Pickup> pickups=new ArrayList<>();
        if(!f[slots+4].isEmpty())for(String entry:f[slots+4].split(";")) {
            String[] v=entry.split(",",-1);if(v.length!=3)throw new IllegalArgumentException("Invalid pickup");
            pickups.add(new Pickup(PowerUpType.valueOf(v[0]),finite(v[1]),finite(v[2])));
        }
        if(!f[slots+5].equals("OVER") && !f[slots+5].equals("PLAYING"))throw new IllegalArgumentException("Invalid match status");
        double[] legacy=numbers(f[slots+6],11),cooldowns=numbers(f[slots+7],slots);
        for(double value:legacy)if(value<0)throw new IllegalArgumentException("Invalid legacy statistics");
        for(double value:cooldowns)if(value<0)throw new IllegalArgumentException("Invalid cooldown");
        int winner=Integer.parseInt(f[slots+8]);if(winner<0 || winner>slots)throw new IllegalArgumentException("Invalid winner");
        double[][] stats=new double[GameRoom.MAX_PLAYERS][7];double protection=0;
        if(slots==GameRoom.MAX_PLAYERS) {
            String[] rows=f[15].split(";",-1);if(rows.length!=GameRoom.MAX_PLAYERS)throw new IllegalArgumentException("Invalid statistics");
            for(int i=0;i<rows.length;i++) {
                String[] v=rows[i].split(",",-1);if(v.length!=6 && v.length!=7)throw new IllegalArgumentException("Invalid statistics");
                for(int j=0;j<v.length;j++) {
                    stats[i][j]=nonnegative(v[j]);
                    if(j>=2 && (stats[i][j]>Integer.MAX_VALUE || stats[i][j]!=(int)stats[i][j]))throw new IllegalArgumentException("Invalid statistic counter");
                }
            }
            protection=nonnegative(f[16]);if(protection>1.5)throw new IllegalArgumentException("Invalid protection");
        }else {
            System.arraycopy(legacy,0,stats[0],0,5);System.arraycopy(legacy,5,stats[1],0,5);
        }
        return new WorldSnapshot(elapsed,tanks,bullets,walls,pickups,legacy,cooldowns,stats,protection,f[slots+5].equals("OVER"),winner);
    }
    private static double[] numbers(String text,int length) {
        String[] values=text.split(",",-1);if(values.length!=length)throw new IllegalArgumentException("Invalid field count");
        double[] numbers=new double[length];for(int i=0;i<length;i++)numbers[i]=finite(values[i]);return numbers;
    }
    private static double finite(String text){double v=Double.parseDouble(text);if(!Double.isFinite(v))throw new IllegalArgumentException("Nonfinite value");return v;}
    private static double nonnegative(String text){double v=finite(text);if(v<0)throw new IllegalArgumentException("Negative value");return v;}
}
