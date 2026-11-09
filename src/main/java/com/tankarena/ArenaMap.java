package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import java.util.ArrayList;
import java.util.List;

/** Data-only layouts keep new arenas separate from combat and rendering logic. */
enum ArenaMap {
    TRAINING_GROUNDS("TRAINING GROUNDS", "Open lanes and moderate cover for learning the controls.",
            new double[][]{
                    {225, 95, 28, 175, 0}, {225, 350, 28, 175, 0},
                    {365, 155, 155, 26, 1}, {365, 439, 155, 26, 1},
                    {595, 95, 28, 175, 0}, {595, 350, 28, 175, 0},
                    {750, 180, 115, 26, 1}, {750, 414, 115, 26, 1}
            }),
    FORTRESS("FORTRESS", "Dense defensive cover, narrow routes, and destructible barricades.",
            new double[][]{
                    {205, 70, 32, 195, 0}, {205, 355, 32, 195, 0},
                    {320, 90, 150, 28, 0}, {320, 502, 150, 28, 0},
                    {480, 185, 34, 250, 0}, {580, 82, 155, 28, 0},
                    {580, 510, 155, 28, 0}, {755, 150, 32, 320, 0},
                    {275, 286, 72, 26, 1}, {390, 365, 72, 26, 1},
                    {625, 285, 72, 26, 1}, {675, 365, 60, 26, 1}
            }),
    CROSSFIRE("CROSSFIRE", "Long sight lines with separated cover for deliberate positioning.",
            new double[][]{
                    {275, 105, 26, 155, 0}, {275, 360, 26, 155, 0},
                    {700, 105, 26, 155, 0}, {700, 360, 26, 155, 0},
                    {430, 180, 80, 24, 1}, {510, 416, 80, 24, 1},
                    {385, 292, 28, 72, 1}, {587, 250, 28, 72, 1}
            }),
    INDUSTRIAL_WARZONE("INDUSTRIAL WARZONE", "Warehouses, rail yards and a contested central loading plaza.", 2800, 1800,
            mirrored(2800,1800,new double[][]{
                    {480,390,380,210,0},{480,1200,380,210,0},
                    {1020,360,210,65,0},{1020,510,65,190,0},{1010,1110,65,190,0},
                    {520,800,200,65,0},{840,920,180,55,1},{1040,780,70,180,0},
                    {1250,650,160,40,1},{980,1480,210,60,0},{620,1030,130,40,1},
                    {350,250,80,100,0},{350,1450,80,100,0},{1330,340,140,50,0}
            })),
    DESERT_OUTPOST("DESERT OUTPOST", "Rock shelves and fortified outposts divide broad desert firing lanes.", 3200, 2000,
            mirrored(3200,2000,new double[][]{
                    {540,480,240,170,0},{540,1350,240,170,0},
                    {1020,350,150,105,0},{1050,700,170,120,0},{1020,1180,170,120,0},
                    {500,920,150,110,0},{820,1040,130,45,1},{1300,920,120,160,0},
                    {1430,650,180,40,1},{1180,1550,160,110,0},{780,780,120,40,1},
                    {350,250,80,100,0},{350,1650,80,100,0},{1530,340,140,50,0}
            })),
    URBAN_RUINS("URBAN RUINS", "Four ruined districts, wide cross streets and a contested civic plaza.", 3000, 2000,
            mirrored(3000,2000,new double[][]{
                    {500,420,300,240,0},{500,1340,300,240,0},
                    {1060,460,220,220,0},{1060,1320,220,220,0},
                    {540,860,220,280,0},{930,900,160,70,1},{1220,850,80,140,0},
                    {1380,730,170,45,1},{850,1180,110,40,1},{900,300,120,60,0},
                    {350,250,80,100,0},{350,1650,80,100,0},{1430,340,140,50,0}
            }));

    /** Half-turn symmetry preserves corresponding routes and cover without scaling old walls. */
    private static double[][] mirrored(double width,double height,double[][] half) {
        double[][] all=new double[half.length*2][];
        for(int i=0;i<half.length;i++) {
            double[] b=half[i];all[i]=b.clone();
            all[i+half.length]=new double[]{width-b[0]-b[2],height-b[1]-b[3],b[2],b[3],b[4]};
        }
        return all;
    }

    private final String title;
    private final String description;
    private final double[][] obstacles;
    private final double width;
    private final double height;

    ArenaMap(String title, String description, double[][] obstacles) {
        this(title, description, 1000, 620, obstacles);
    }

    ArenaMap(String title, String description, double width, double height, double[][] obstacles) {
        this.title = title;
        this.description = description;
        this.obstacles = obstacles;
        this.width = width;
        this.height = height;
    }

    double getWidth() { return width; }
    double getHeight() { return height; }
    boolean isLargeArena() { return width > 1000; }
    Color terrainColor() {
        return switch (this) {
            case DESERT_OUTPOST -> Color.web("#544631");
            case URBAN_RUINS -> Color.web("#292f35");
            case INDUSTRIAL_WARZONE -> Color.web("#253332");
            default -> Color.web("#182321");
        };
    }

    String getName() { return title; }
    String getDescription() { return description; }
    double getPlayerX() { return 105; }
    double getPlayerY() { return GameWorld.HEIGHT / 2; }
    double getEnemyX() { return GameWorld.WIDTH - 105; }
    double getEnemyY() { return GameWorld.HEIGHT / 2; }
    double getSpawnX(int slot) {
        checkSlot(slot);
        if (isLargeArena()) return switch (slot) {
            case 0, 5 -> 150;
            case 1, 4 -> width - 150;
            default -> width / 2;
        };
        return switch (slot) {
            case 0 -> 105;
            case 1 -> GameWorld.WIDTH - 105;
            case 2 -> 105;
            case 3, 5 -> width - 105;
            default -> 105;
        };
    }
    double getSpawnY(int slot) {
        checkSlot(slot);
        if (isLargeArena()) return switch (slot) {
            case 0, 4 -> 300;
            case 1, 5 -> height - 300;
            case 2 -> 140;
            default -> height - 140;
        };
        return switch (slot) {
            case 0 -> GameWorld.HEIGHT / 2;
            case 1 -> GameWorld.HEIGHT / 2;
            case 2 -> 140;
            case 3, 4 -> 480;
            default -> 140;
        };
    }
    int getWallCount() { return obstacles.length; }
    private static void checkSlot(int slot) {
        if (slot < 0 || slot >= GameRoom.MAX_PLAYERS) throw new IllegalArgumentException("Invalid spawn slot: " + slot);
    }

    double[][] powerUpPoints() {
        if (!isLargeArena()) return new double[][]{{500,310},{500,95},{500,525},{335,310},{665,310},
                {310,90},{690,90},{310,530},{690,530},{130,310},{870,310}};
        return new double[][]{{width/2-120,height/2},{width/2+120,height/2},
                {width/2,height/2-440},{width/2,height/2+440},
                {width/2-480,height/2-350},{width/2+480,height/2+350},
                {width/2-600,height/2+100},{width/2+600,height/2-100}};
    }

    double[][] combatZones() {
        return new double[][]{{width/2,height/2},{width*.14,height*.35},
                {width*.86,height*.65},{width*.14,height*.65},{width*.86,height*.35}};
    }

    void renderPreview(GraphicsContext graphics, double width, double height) {
        double scaleX = Math.min(width / this.width, height / this.height);
        double scaleY = scaleX;
        graphics.setFill(terrainColor());
        graphics.fillRect(0, 0, width, height);
        graphics.save();
        graphics.translate((width-this.width*scaleX)/2, (height-this.height*scaleY)/2);
        graphics.save();graphics.scale(scaleX,scaleY);graphics.beginPath();graphics.rect(0,0,this.width,this.height);graphics.clip();
        BattlefieldArtwork.ground(graphics,this,0,0,this.width,this.height);
        for(Wall wall:createWalls())wall.render(graphics,this);graphics.restore();
        for (int slot = 0; slot < GameRoom.MAX_PLAYERS; slot++) {
            graphics.setFill(PlayerPalette.color(slot));
            graphics.fillOval(getSpawnX(slot)*scaleX-3, getSpawnY(slot)*scaleY-3,6,6);
        }
        graphics.restore();
    }

    List<Wall> createWalls() {
        List<Wall> walls = new ArrayList<>(obstacles.length);
        for (double[] obstacle : obstacles) {
            walls.add(new Wall(obstacle[0], obstacle[1], obstacle[2], obstacle[3], obstacle[4] == 1));
        }
        return walls;
    }
}
