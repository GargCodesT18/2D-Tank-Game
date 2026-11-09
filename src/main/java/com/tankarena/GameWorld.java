package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/** Owns battlefield entities and combat for single-player duels and authoritative six-player matches. */
final class GameWorld {
    static final double WIDTH = 1000;
    static final double HEIGHT = 620;

    enum EnemyState { APPROACH, COMBAT, RETREAT }

    static final class PlayerInput {
        final boolean up, down, left, right, fire;
        final double aimX, aimY;

        PlayerInput(boolean up, boolean down, boolean left, boolean right,
                    double aimX, double aimY, boolean fire) {
            if(!Double.isFinite(aimX) || !Double.isFinite(aimY))throw new IllegalArgumentException("Invalid aim coordinates");
            this.up = up;
            this.down = down;
            this.left = left;
            this.right = right;
            this.aimX = aimX;
            this.aimY = aimY;
            this.fire = fire;
        }
    }

    private final List<Wall> walls = new ArrayList<>();
    private final List<Bullet> bullets = new ArrayList<>();
    private final List<PowerUp> powerUps = new ArrayList<>();
    private final List<Tank> tanks = new ArrayList<>();
    private final double[] fireTimers = new double[GameRoom.MAX_PLAYERS];
    private final double[] playerDamageDealt = new double[GameRoom.MAX_PLAYERS];
    private final double[] playerDamageReceived = new double[GameRoom.MAX_PLAYERS];
    private final int[] playerShotsFiredArray = new int[GameRoom.MAX_PLAYERS];
    private final int[] playerShotsHitArray = new int[GameRoom.MAX_PLAYERS];
    private final int[] playerPowerUpsArray = new int[GameRoom.MAX_PLAYERS];
    private final boolean[] activeSlots = new boolean[GameRoom.MAX_PLAYERS];
    private final int[] kills = new int[GameRoom.MAX_PLAYERS];
    private final int[] playerWallsDestroyed = new int[GameRoom.MAX_PLAYERS];
    int getPlayerWallsDestroyed(int slot){return slot>=0 && slot<GameRoom.MAX_PLAYERS?playerWallsDestroyed[slot]:0;}
    private double spawnProtection;
    private final double[] visualX = new double[GameRoom.MAX_PLAYERS], visualY = new double[GameRoom.MAX_PLAYERS];
    private boolean presentationEnabled, presentationInitialized;
    void enablePresentation() { presentationEnabled = true; }
    double getVisualX(int index) { return presentationEnabled && presentationInitialized ? visualX[index] : tanks.get(index).getX(); }
    double getVisualY(int index) { return presentationEnabled && presentationInitialized ? visualY[index] : tanks.get(index).getY(); }
    void updatePresentation(double dt) {
        if(!presentationEnabled)return;
        double alpha=presentationInitialized?1-Math.exp(-22*Math.max(0,Math.min(dt,0.1))):1;
        for(int i=0;i<tanks.size();i++) {
            visualX[i]+=(tanks.get(i).getX()-visualX[i])*alpha;
            visualY[i]+=(tanks.get(i).getY()-visualY[i])*alpha;
        }
        presentationInitialized=true;
    }
    private final ArenaMap arena;
    double getWidth() { return arena.getWidth(); }
    double getHeight() { return arena.getHeight(); }
    double[][] getCombatZones() { return arena.combatZones(); }
    boolean isSlotActive(int slot) { return slot >= 0 && slot < activeSlots.length && activeSlots[slot]; }
    int getKills(int slot) { return slot >= 0 && slot < kills.length ? kills[slot] : 0; }
    double getSpawnProtection() { return spawnProtection; }

    private final TankType playerType;
    private final TankType enemyType;
    private final Random random;
    private final boolean enemyAiEnabled;
    private DifficultyProfile difficulty=DifficultyProfile.NORMAL;
    private int botCount=1;
    private final List<BotController> botControllers=new ArrayList<>();
    private NavigationGrid navigation;
    private RegenerationRules regenerationRules = RegenerationRules.DEFAULT;
    private boolean snapshotDriven;
    private boolean networkGameOver;
    private int networkWinner;
    boolean isNetworkGameOver() { return networkGameOver; }
    int getNetworkWinner() { return networkWinner; }
    MatchResult.Outcome soloOutcome() {
        if (!player.isAlive() && getAliveEnemyCount()==0) return MatchResult.Outcome.DRAW;
        if (!player.isAlive()) return MatchResult.Outcome.DEFEAT;
        return getAliveEnemyCount()==0?MatchResult.Outcome.VICTORY:null;
    }
    void configureRegeneration(RegenerationRules rules) {
        if (snapshotDriven) throw new IllegalStateException("Presentation cannot configure simulation");
        regenerationRules = java.util.Objects.requireNonNull(rules);
    }
    private void advanceRegeneration(double dt) {
        if (snapshotDriven) throw new IllegalStateException("Presentation cannot advance simulation");
        for (Tank tank : tanks) tank.updateRegeneration(dt, regenerationRules);
    }
    private CombatEffects visuals;
    private GraphicsQuality visualQuality=GraphicsQuality.HIGH;
    private boolean reducedMotion,cameraShake=true;
    void configureVisuals(GraphicsQuality quality,boolean reduced,boolean shake) {
        visualQuality=quality;reducedMotion=reduced;cameraShake=shake;
        if(visuals==null)visuals=new CombatEffects(quality,reduced,shake);else visuals.configure(quality,reduced,shake);
    }
    void updateVisuals(double dt){if(visuals!=null)visuals.update(this,Math.max(0,Math.min(.05,dt)));}
    double getShakeX(){return visuals==null?0:visuals.shakeX();}
    double getShakeY(){return visuals==null?0:visuals.shakeY();}
    CombatEffects getVisuals(){return visuals;}
    List<Wall> visualWalls(){return walls;}
    void configureSinglePlayer(DifficultyProfile difficulty,int count) {
        if(!enemyAiEnabled || difficulty==null || count<1 || count>5)throw new IllegalArgumentException("Invalid skirmish setup");
        this.difficulty=difficulty;botCount=count;reset();
    }
    int getAliveEnemyCount(){return (int)tanks.stream().filter(t->t!=player&&t.isAlive()).count();}
    int getBotCount(){return botControllers.size();}
    BotController.State getBotState(int index){return botControllers.get(index).state();}
    NavigationGrid getNavigation(){return navigation;}
    private Tank player;
    private Tank enemy;
    private EnemyState enemyState = EnemyState.APPROACH;
    private double playerFireTimer;
    private double enemyFireTimer;
    private int playerShotsFired;
    private int enemyShotsFired;
    private int playerShotsHit;
    private int powerUpsCollected;
    private int wallsDestroyed;
    private double damageDealt;
    private double damageReceived;
    private double enemyDamageDealt;
    private double enemyDamageReceived;
    private int enemyShotsHit;
    private int enemyPowerUpsCollected;
    private double networkElapsed;
    private double powerUpSpawnTimer = 16;

    GameWorld() {
        this(TankType.ASSAULT, TankType.GUARDIAN, ArenaMap.TRAINING_GROUNDS, true, new Random());
    }

    GameWorld(boolean enemyAiEnabled) {
        this(TankType.ASSAULT, TankType.GUARDIAN, ArenaMap.TRAINING_GROUNDS, enemyAiEnabled, new Random());
    }

    GameWorld(TankType playerType, ArenaMap arena) {
        this(playerType, playerType.counterOpponent(), arena, true, new Random());
    }

    GameWorld(TankType playerType, TankType enemyType, ArenaMap arena) {
        this(playerType, enemyType, arena, true, new Random());
    }

    GameWorld(TankType playerType, TankType enemyType, ArenaMap arena, boolean enemyAiEnabled) {
        this(playerType, enemyType, arena, enemyAiEnabled, new Random());
    }

    GameWorld(List<TankType> playerTypes, ArenaMap arena) {
        this(playerTypes, arena, new Random());
    }

    GameWorld(List<TankType> playerTypes, ArenaMap arena, Random random) {
        this.playerType = (playerTypes != null && !playerTypes.isEmpty()) ? playerTypes.get(0) : TankType.ASSAULT;
        this.enemyType = (playerTypes != null && playerTypes.size() > 1) ? playerTypes.get(1) : TankType.GUARDIAN;
        this.arena = arena;
        this.enemyAiEnabled = false;
        this.random = random;
        resetMultiplayer(playerTypes);
    }

    GameWorld(TankType playerType, TankType enemyType, ArenaMap arena,
                      boolean enemyAiEnabled, Random random) {
        this.playerType = playerType;
        this.enemyType = enemyType;
        this.arena = arena;
        this.enemyAiEnabled = enemyAiEnabled;
        this.random = random;
        reset();
    }

    double getPlayerHealth() { return player.getHealth(); }
    double getEnemyHealth() { return enemy.getHealth(); }
    double getPlayerMaxHealth() { return player.getMaxHealth(); }
    double getEnemyMaxHealth() { return enemy.getMaxHealth(); }
    double getPlayerX() { return player.getX(); }
    double getPlayerY() { return player.getY(); }
    double getEnemyX() { return enemy.getX(); }
    double getEnemyY() { return enemy.getY(); }
    double getPlayerSpeed() { return player.getMovementSpeed(); }
    double getEnemySpeed() { return enemy.getMovementSpeed(); }
    double getEnemyBodyAngle() { return enemy.getBodyAngle(); }
    double getPlayerFireCooldown() { return player.effectiveCooldown(); }
    double getPlayerFireTimer() { return playerFireTimer; }
    double getEnemyFireCooldown() { return enemy.effectiveCooldown(); }
    double getEnemyFireTimer() { return enemyFireTimer; }
    EnemyState getEnemyState() { return enemyState; }
    int getBulletCount() { return bullets.size(); }
    boolean isPlayerAlive() { return player.isAlive(); }
    boolean isEnemyAlive() { return getAliveEnemyCount()>0; }
    boolean hasLineOfSight() { return hasLineOfSight(enemy, player); }
    String getArenaName() { return arena.getName(); }
    double getPlayerDamageDealt() { return damageDealt; }
    double getPlayerDamageReceived() { return damageReceived; }
    int getPlayerShotsFired() { return playerShotsFired; }
    int getEnemyShotsFired() { return enemyShotsFired; }
    int getPlayerShotsHit() { return playerShotsHit; }
    TankType getPlayerType() { return playerType; }
    TankType getEnemyType() { return enemyType; }
    int getWallsDestroyed() { return wallsDestroyed; }
    int getPowerUpsCollected() { return powerUpsCollected; }
    int getRemainingWallCount() { return (int) walls.stream().filter(w -> !w.isDestroyed()).count(); }
    int getPowerUpCount() { return powerUps.size(); }
    PowerUp getPowerUpAt(int index) { return powerUps.get(index); }
    boolean hasPowerUpSpawnPoint(double x, double y) { return isValidPowerUpPosition(x, y); }
    String getActiveBoostText() {
        StringBuilder text = new StringBuilder();
        for (PowerUpType boost : PowerUpType.values()) {
            double seconds = player.getBoostTime(boost);
            if (seconds <= 0) continue;
            if (text.length() > 0) text.append("   ");
            text.append(boost.getDisplayName()).append(' ')
                    .append(String.format("%.1f", seconds)).append('s');
        }
        return text.length() == 0 ? "NONE" : text.toString();
    }
    String getEnemyActiveBoostText() {
        StringBuilder text = new StringBuilder();
        for (PowerUpType boost : PowerUpType.values()) {
            double seconds = enemy.getBoostTime(boost);
            if (seconds <= 0) continue;
            if (text.length() > 0) text.append("   ");
            text.append(boost.getDisplayName()).append(' ').append(String.format("%.1f", seconds)).append('s');
        }
        return text.length() == 0 ? "NONE" : text.toString();
    }
    double getNetworkElapsed() { return networkElapsed; }
    double getEnemyDamageDealt() { return enemyDamageDealt; }
    double getEnemyDamageReceived() { return enemyDamageReceived; }
    int getEnemyShotsHit() { return enemyShotsHit; }
    int getEnemyPowerUpsCollected() { return enemyPowerUpsCollected; }
    boolean isDestructionAnimationComplete() {
        return (player.isAlive() || player.isDestructionComplete())
                && (enemy.isAlive() || enemy.isDestructionComplete());
    }

    /** Compact delimiter-based snapshot used by the TCP protocol; server remains the simulation owner. */
    String networkSnapshot(double elapsedSeconds, boolean gameOver) {
        StringBuilder out = new StringBuilder("STATE|").append(elapsedSeconds).append('|');
        for (int i=0; i<GameRoom.MAX_PLAYERS; i++) {
            out.append(i<tanks.size() && activeSlots[i] ? tankSnapshot(tanks.get(i)) : "NONE").append('|');
        }
        for (Bullet bullet : bullets) {
            if (out.charAt(out.length() - 1) != '|') out.append(';');
            int ownerId = tanks.indexOf(bullet.getOwner()) + 1;
            out.append(ownerId > 0 ? ownerId : 1).append(',')
                    .append(bullet.getX()).append(',')
                    .append(bullet.getY()).append(',')
                    .append(bullet.getAngle()).append(',')
                    .append(bullet.getDamage());
        }
        out.append('|');
        for (Wall wall : walls) {
            if (out.charAt(out.length() - 1) != '|') out.append(',');
            out.append(wall.getHealth());
        }
        out.append('|');
        for (PowerUp powerUp : powerUps) {
            if (out.charAt(out.length() - 1) != '|') out.append(';');
            out.append(powerUp.getType().name()).append(',').append(powerUp.getX()).append(',').append(powerUp.getY());
        }
        out.append('|').append(gameOver ? "OVER" : "PLAYING").append('|')
                .append(damageDealt).append(',').append(damageReceived).append(',')
                .append(playerShotsFired).append(',').append(playerShotsHit).append(',').append(powerUpsCollected).append(',')
                .append(enemyDamageDealt).append(',').append(enemyDamageReceived).append(',')
                .append(enemyShotsFired).append(',').append(enemyShotsHit).append(',').append(enemyPowerUpsCollected).append(',')
                .append(wallsDestroyed).append('|');
        for (int i=0;i<fireTimers.length;i++) { if(i>0) out.append(','); out.append(fireTimers[i]); }
        out.append('|').append(getWinnerPlayerId()).append('|');
        for (int i=0;i<GameRoom.MAX_PLAYERS;i++) {
            if(i>0) out.append(';');
            out.append(playerDamageDealt[i]).append(',').append(playerDamageReceived[i]).append(',')
                    .append(playerShotsFiredArray[i]).append(',').append(playerShotsHitArray[i]).append(',')
                    .append(playerPowerUpsArray[i]).append(',').append(kills[i]).append(',').append(playerWallsDestroyed[i]);
        }
        out.append('|').append(spawnProtection);
        return out.toString();
    }

    void applyNetworkSnapshot(String message) {
        final WorldSnapshot state;
        try { state=WorldSnapshot.parse(message); }
        catch(IllegalArgumentException invalid) { return; }
        if(state.walls().length!=walls.size())return;
        for(double[] tank:state.tanks()) if(tank!=null && (tank[0]<0 || tank[0]>getWidth() || tank[1]<0 || tank[1]>getHeight()))return;
        snapshotDriven=true;
        networkGameOver=state.over();networkWinner=state.winner();
        networkElapsed=state.elapsed();spawnProtection=state.protection();
        for(int i=0;i<state.tanks().length;i++) {
            ensureTankCapacity(i);activeSlots[i]=state.tanks()[i]!=null;
            if(!activeSlots[i])tanks.get(i).takeDamage(99999);
            else {
                double[] v=state.tanks()[i];
                tanks.get(i).applyNetworkState(v[0],v[1],v[2],v[3],v[4],java.util.Arrays.copyOfRange(v,5,v.length));
            }
        }
        for(int i=state.tanks().length;i<tanks.size();i++){activeSlots[i]=false;tanks.get(i).takeDamage(99999);}
        for(int i=0;i<GameRoom.MAX_PLAYERS;i++) {
            double[] v=state.stats()[i];
            if(i<tanks.size() && v[2]>playerShotsFiredArray[i])tanks.get(i).markFired();
            playerDamageDealt[i]=v[0];playerDamageReceived[i]=v[1];playerShotsFiredArray[i]=(int)v[2];
            playerShotsHitArray[i]=(int)v[3];playerPowerUpsArray[i]=(int)v[4];kills[i]=(int)v[5];playerWallsDestroyed[i]=(int)v[6];
        }
        bullets.clear();
        for(WorldSnapshot.Projectile b:state.bullets()) {
            Tank owner=tanks.get(b.owner()-1);
            bullets.add(new Bullet(owner,b.x(),b.y(),b.angle(),b.damage(),owner.getBulletSpeed()));
        }
        for(int i=0;i<walls.size();i++)walls.get(i).applyNetworkHealth(state.walls()[i]);
        powerUps.clear();
        for(WorldSnapshot.Pickup p:state.pickups())powerUps.add(new PowerUp(p.type(),p.x(),p.y()));
        double[] v=state.legacyStats();
        damageDealt=v[0];damageReceived=v[1];playerShotsFired=(int)v[2];playerShotsHit=(int)v[3];powerUpsCollected=(int)v[4];
        enemyDamageDealt=v[5];enemyDamageReceived=v[6];enemyShotsFired=(int)v[7];enemyShotsHit=(int)v[8];enemyPowerUpsCollected=(int)v[9];wallsDestroyed=(int)v[10];
        java.util.Arrays.fill(fireTimers,0);
        System.arraycopy(state.cooldowns(),0,fireTimers,0,state.cooldowns().length);
        playerFireTimer=fireTimers[0];enemyFireTimer=fireTimers[1];
    }

    private void ensureTankCapacity(int index) {
        while (tanks.size() <= index) {
            int slot = tanks.size();
            TankType type = TankType.ASSAULT;
            Color color = PlayerPalette.color(slot);
            Tank tank = new Tank(arena.getSpawnX(slot), arena.getSpawnY(slot), type, color, slot > 0);
            tank.useIdentityColors();
            tanks.add(tank);
        }
        player = tanks.get(0);
        enemy = tanks.size() > 1 ? tanks.get(1) : player;
    }

    private static String tankSnapshot(Tank tank) {
        StringBuilder state = new StringBuilder().append(tank.getX()).append(',').append(tank.getY()).append(',')
                .append(tank.getBodyAngle()).append(',').append(tank.getTurretAngle()).append(',').append(tank.getHealth());
        for (PowerUpType boost : PowerUpType.values()) state.append(',').append(tank.getBoostTime(boost));
        return state.toString();
    }

    void reset() {
        networkGameOver=false;networkWinner=0;
        if(visuals!=null)visuals=new CombatEffects(visualQuality,reducedMotion,cameraShake);
        player = new Tank(arena.isLargeArena()?arena.getSpawnX(0):arena.getPlayerX(), arena.isLargeArena()?arena.getSpawnY(0):arena.getPlayerY(), playerType,
                tankColor(playerType, false), false);
        enemy = new Tank(arena.isLargeArena()?arena.getSpawnX(1):arena.getEnemyX(), arena.isLargeArena()?arena.getSpawnY(1):arena.getEnemyY(), enemyType,
                tankColor(enemyType, true), true);
        tanks.clear();
        tanks.add(player);
        tanks.add(enemy);
        if(enemyAiEnabled)for(int i=2;i<=botCount;i++) {
            TankType type=TankType.values()[(i-1)%TankType.values().length];
            tanks.add(new Tank(arena.getSpawnX(i),arena.getSpawnY(i),type,PlayerPalette.color(i),true));
        }
        java.util.Arrays.fill(activeSlots, false);
        for(int i=0;i<tanks.size();i++)activeSlots[i]=true;
        java.util.Arrays.fill(kills,0);
        java.util.Arrays.fill(playerWallsDestroyed,0);
        spawnProtection = 0;
        walls.clear();
        walls.addAll(arena.createWalls());
        navigation=new NavigationGrid(getWidth(),getHeight(),walls);botControllers.clear();
        if(enemyAiEnabled)for(int i=1;i<tanks.size();i++)botControllers.add(new BotController(tanks.get(i),difficulty,navigation,random));
        bullets.clear();
        powerUps.clear();
        playerFireTimer = 0;
        enemyFireTimer = enemy.effectiveCooldown();
        java.util.Arrays.fill(fireTimers, 0);
        java.util.Arrays.fill(playerDamageDealt, 0);
        java.util.Arrays.fill(playerDamageReceived, 0);
        java.util.Arrays.fill(playerShotsFiredArray, 0);
        java.util.Arrays.fill(playerShotsHitArray, 0);
        java.util.Arrays.fill(playerPowerUpsArray, 0);
        enemyState = EnemyState.APPROACH;
        playerShotsFired = 0;
        enemyShotsFired = 0;
        playerShotsHit = 0;
        damageDealt = 0;
        damageReceived = 0;
        enemyDamageDealt = 0;
        enemyDamageReceived = 0;
        enemyShotsHit = 0;
        enemyPowerUpsCollected = 0;
        networkElapsed = 0;
        powerUpsCollected = 0;
        wallsDestroyed = 0;
        powerUpSpawnTimer = 16;
    }

    void resetMultiplayer(List<TankType> playerTypes) {
        networkGameOver=false;networkWinner=0;
        tanks.clear();
        if (playerTypes == null || playerTypes.size() < 2 || playerTypes.size() > GameRoom.MAX_PLAYERS
                || playerTypes.stream().filter(java.util.Objects::nonNull).count() < 2)
            throw new IllegalArgumentException("Multiplayer requires 2–6 occupied slots");
        java.util.Arrays.fill(activeSlots, false);
        java.util.Arrays.fill(kills, 0);
        java.util.Arrays.fill(playerWallsDestroyed,0);
        spawnProtection = 1.5;
        presentationInitialized=false;
        damageDealt=damageReceived=enemyDamageDealt=enemyDamageReceived=0;
        playerShotsFired=enemyShotsFired=playerShotsHit=enemyShotsHit=powerUpsCollected=enemyPowerUpsCollected=0;
        for (int i = 0; i < playerTypes.size(); i++) {
            TankType type = playerTypes.get(i);
            activeSlots[i] = type != null;
            Tank tank = new Tank(arena.getSpawnX(i), arena.getSpawnY(i),
                    type == null ? TankType.ASSAULT : type, PlayerPalette.color(i), i > 0);
            tank.useIdentityColors();
            if(type == null) tank.takeDamage(99999);
            tanks.add(tank);
        }
        player = tanks.get(0);
        enemy = tanks.size() > 1 ? tanks.get(1) : player;
        walls.clear();
        walls.addAll(arena.createWalls());
        bullets.clear();
        powerUps.clear();
        java.util.Arrays.fill(fireTimers, 0);
        java.util.Arrays.fill(playerDamageDealt, 0);
        java.util.Arrays.fill(playerDamageReceived, 0);
        java.util.Arrays.fill(playerShotsFiredArray, 0);
        java.util.Arrays.fill(playerShotsHitArray, 0);
        java.util.Arrays.fill(playerPowerUpsArray, 0);
        playerFireTimer = 0;
        enemyFireTimer = 0;
        networkElapsed = 0;
        wallsDestroyed = 0;
        powerUpSpawnTimer = 16;
    }

    void update(double deltaSeconds, boolean up, boolean down, boolean left, boolean right,
                double aimX, double aimY, boolean fireRequested) {
        if(!Double.isFinite(aimX) || !Double.isFinite(aimY))throw new IllegalArgumentException("Invalid aim coordinates");
        double dt = checkedStep(deltaSeconds);
        advanceRegeneration(dt);
        for(Tank tank:tanks)tank.updateEffects(dt);
        updateWallEffects(dt);
        updatePowerUps(dt);
        double aimAngle = Math.atan2(aimY - player.getY(), aimX - player.getX());
        if (fireRequested) player.aimAt(aimX, aimY);
        else player.turnTurretToward(aimAngle, Math.toRadians(720) * dt);

        if (player.isAlive()) {
            updatePlayerMovement(dt, up, down, left, right);
            playerFireTimer = Math.max(0, playerFireTimer - dt);
            if (fireRequested && playerFireTimer <= 0) {
                fire(player, player.getTurretAngle());
                playerFireTimer = player.effectiveCooldown();
            }
        }

        if (player.isAlive() && enemyAiEnabled) {
            for(BotController bot:botControllers)bot.update(this,player,dt);
            enemyFireTimer=botControllers.get(0).cooldown();
            enemyState=switch(botControllers.get(0).state()) {
                case ATTACK,REPOSITION -> EnemyState.COMBAT;
                case RETREAT -> EnemyState.RETREAT;
                default -> EnemyState.APPROACH;
            };
        }

        updateBullets(dt);
    }

    /** Server tick for two to six human players with stable slot indices. */
    void updateMultiplayer(double deltaSeconds, List<PlayerInput> inputs) {
        double dt = checkedStep(deltaSeconds);
        advanceRegeneration(dt);
        spawnProtection = Math.max(0, spawnProtection - dt);
        for (Tank t : tanks) t.updateEffects(dt);
        updateWallEffects(dt);
        updatePowerUps(dt);
        for (int i = 0; i < tanks.size() && i < inputs.size(); i++) {
            Tank tank = tanks.get(i);
            PlayerInput in = inputs.get(i);
            if (in != null) {
                updateNetworkTank(tank, i, dt, in.up, in.down, in.left, in.right, in.aimX, in.aimY, in.fire);
            }
        }
        updateBullets(dt);
    }

    private static double checkedStep(double seconds) {
        if(!Double.isFinite(seconds) || seconds<0)throw new IllegalArgumentException("Invalid simulation step");
        return Math.min(seconds,0.05);
    }

    /** Server-only two-player legacy tick delegate. */
    void updateMultiplayer(double deltaSeconds, boolean p1Up, boolean p1Down, boolean p1Left,
                           boolean p1Right, double p1AimX, double p1AimY, boolean p1Fire,
                           boolean p2Up, boolean p2Down, boolean p2Left, boolean p2Right,
                           double p2AimX, double p2AimY, boolean p2Fire) {
        List<PlayerInput> inputs = List.of(
                new PlayerInput(p1Up, p1Down, p1Left, p1Right, p1AimX, p1AimY, p1Fire),
                new PlayerInput(p2Up, p2Down, p2Left, p2Right, p2AimX, p2AimY, p2Fire)
        );
        updateMultiplayer(deltaSeconds, inputs);
    }

    private void updateNetworkTank(Tank tank, int index, double dt, boolean up, boolean down,
                                  boolean left, boolean right, double aimX, double aimY,
                                  boolean fireRequested) {
        if (!tank.isAlive()) return;
        double dx = (right ? 1 : 0) - (left ? 1 : 0);
        double dy = (down ? 1 : 0) - (up ? 1 : 0);
        if (dx != 0 || dy != 0) {
            double length = Math.hypot(dx, dy);
            dx /= length;
            dy /= length;
            tank.turnBodyToward(Math.atan2(dy, dx), Math.toRadians(600) * dt);
            moveTank(tank, dx * tank.effectiveSpeed() * dt, dy * tank.effectiveSpeed() * dt);
        }
        tank.aimAt(aimX, aimY);
        if (index >= 0 && index < fireTimers.length) {
            fireTimers[index] = Math.max(0, fireTimers[index] - dt);
            if (fireRequested && fireTimers[index] <= 0) {
                fire(tank, tank.getTurretAngle(), index);
                fireTimers[index] = tank.effectiveCooldown();
            }
        }
        if (index == 0) playerFireTimer = fireTimers[0];
        else if (index == 1) enemyFireTimer = fireTimers[1];
    }

    void updateEffects(double deltaSeconds) {
        double dt = Math.max(0, Math.min(deltaSeconds, 0.05));
        for (Tank t : tanks) t.updateEffects(dt);
        updateWallEffects(dt);
    }

    void render(GraphicsContext graphics) {
        render(graphics,0,0,getWidth(),getHeight());
    }

    void render(GraphicsContext graphics, double viewX, double viewY, double viewWidth, double viewHeight) {
        graphics.save();
        BattlefieldArtwork.ground(graphics,arena,viewX,viewY,viewWidth,viewHeight);
        if(visuals!=null)visuals.renderGround(graphics,viewX,viewY,viewWidth,viewHeight);
        graphics.setStroke(Color.rgb(232,222,167,.6));graphics.setLineWidth(3);
        graphics.strokeRect(2,2,getWidth()-4,getHeight()-4);
        for (int i = 0; i < tanks.size(); i++) {
            if(activeSlots[i]) renderSpawnMarker(graphics, arena.getSpawnX(i), arena.getSpawnY(i), PlayerPalette.color(i));
        }

        for (Wall wall : walls) {
            if(wall.getX()+wall.getWidth()+8>=viewX && wall.getY()+wall.getHeight()+8>=viewY
                    && wall.getX()<=viewX+viewWidth && wall.getY()<=viewY+viewHeight)wall.render(graphics,arena);
        }
        for (PowerUp powerUp : powerUps) powerUp.render(graphics);
        for (Bullet bullet : bullets) bullet.render(graphics);
        for (Tank tank : tanks) {
            if (!activeSlots[tanks.indexOf(tank)]) continue;
            if(tank.getX()+60<viewX || tank.getY()+60<viewY || tank.getX()-60>viewX+viewWidth || tank.getY()-60>viewY+viewHeight)continue;
            int slot=tanks.indexOf(tank);
            graphics.save();graphics.translate(getVisualX(slot)-tank.getX(),getVisualY(slot)-tank.getY());
            if (tank.isAlive()) tank.render(graphics, tank.isEnemy());
            else tank.renderDestruction(graphics);
            graphics.restore();
        }
        if(visuals!=null)visuals.render(graphics,viewX,viewY,viewWidth,viewHeight);
        graphics.restore();
    }

    void renderMinimap(GraphicsContext g,double x,double y,double width,double height,int localId,BattleCamera camera) {
        g.save();g.translate(x,y);g.setFill(Color.rgb(8,13,18,0.94));g.fillRect(-5,-5,width+10,height+10);
        double sx=width/getWidth(),sy=height/getHeight();
        g.setFill(arena.terrainColor());g.fillRect(0,0,width,height);
        for(Wall wall:walls) {
            if(wall.isDestroyed())continue;
            g.setFill(wall.isDestructible()?Color.web("#b39562"):Color.web("#78858b"));
            g.fillRect(wall.getX()*sx,wall.getY()*sy,wall.getWidth()*sx,wall.getHeight()*sy);
        }
        for(int i=0;i<tanks.size();i++) {
            Tank tank=tanks.get(i);if(!activeSlots[i] || !tank.isAlive())continue;
            g.setFill(PlayerPalette.color(i));g.fillOval(tank.getX()*sx-3,tank.getY()*sy-3,6,6);
            if(i+1==localId){g.setStroke(Color.WHITE);g.strokeOval(tank.getX()*sx-5,tank.getY()*sy-5,10,10);}
        }
        g.setStroke(Color.rgb(255,255,255,0.7));g.strokeRect(camera.getX()*sx,camera.getY()*sy,camera.getViewWidth()*sx,camera.getViewHeight()*sy);
        g.restore();
    }

    private void updatePlayerMovement(double dt, boolean up, boolean down, boolean left, boolean right) {
        double directionX = (right ? 1 : 0) - (left ? 1 : 0);
        double directionY = (down ? 1 : 0) - (up ? 1 : 0);
        if (directionX == 0 && directionY == 0) return;

        double length = Math.hypot(directionX, directionY);
        directionX /= length;
        directionY /= length;
        player.turnBodyToward(Math.atan2(directionY, directionX), Math.toRadians(600) * dt);
        moveTank(player, directionX * player.effectiveSpeed() * dt,
                directionY * player.effectiveSpeed() * dt);
    }

    /** Moves one tank by resolving each axis separately so it slides along walls. */
    private double moveTank(Tank movingTank, double deltaX, double deltaY) {
        double startX = movingTank.getX();
        double startY = movingTank.getY();
        double halfWidth = Tank.WIDTH / 2;
        double halfHeight = Tank.HEIGHT / 2;

        double nextX = clamp(startX + deltaX, halfWidth + 4, getWidth() - halfWidth - 4);
        if (!collidesWithWalls(nextX, startY) && !collidesWithAnyTank(movingTank, nextX, startY)) {
            movingTank.moveTo(nextX, startY);
        }
        double nextY = clamp(startY + deltaY, halfHeight + 4, getHeight() - halfHeight - 4);
        if (!collidesWithWalls(movingTank.getX(), nextY)
                && !collidesWithAnyTank(movingTank, movingTank.getX(), nextY)) {
            movingTank.moveTo(movingTank.getX(), nextY);
        }
        return Math.hypot(movingTank.getX() - startX, movingTank.getY() - startY);
    }

    private double moveTank(Tank movingTank, Tank otherTank, double deltaX, double deltaY) {
        return moveTank(movingTank, deltaX, deltaY);
    }

    private boolean collidesWithWalls(double centerX, double centerY) {
        double halfWidth = Tank.WIDTH / 2;
        double halfHeight = Tank.HEIGHT / 2;
        for (Wall wall : walls) {
            if (wall.intersects(centerX - halfWidth, centerY - halfHeight,
                    centerX + halfWidth, centerY + halfHeight)) return true;
        }
        return false;
    }

    private boolean collidesWithAnyTank(Tank movingTank, double centerX, double centerY) {
        for (Tank other : tanks) {
            if (other != movingTank && other.isAlive()
                    && other.overlaps(centerX, centerY, Tank.WIDTH / 2, Tank.HEIGHT / 2)) {
                return true;
            }
        }
        return false;
    }

    private static boolean collidesWithTank(Tank other, double centerX, double centerY) {
        return other != null && other.isAlive() && other.overlaps(centerX, centerY, Tank.WIDTH / 2, Tank.HEIGHT / 2);
    }

    boolean hasLineOfSight(Tank from, Tank to) {
        for (Wall wall : walls) {
            if (wall.blocksLine(from.getX(), from.getY(), to.getX(), to.getY())) return false;
        }
        return true;
    }

    private void fire(Tank owner, double angle) {
        fire(owner, angle, tanks.indexOf(owner));
    }
    void moveBot(Tank tank,double dx,double dy){moveTank(tank,dx,dy);}
    void fireBot(Tank tank,double angle){fire(tank,angle);}

    private void fire(Tank owner, double angle, int playerIndex) {
        double muzzleDistance = owner.getType().getBarrelLength() + 3;
        bullets.add(new Bullet(owner,
                owner.getX() + Math.cos(angle) * muzzleDistance,
                owner.getY() + Math.sin(angle) * muzzleDistance,
                angle, owner.effectiveDamage(), owner.getBulletSpeed()));
        if (playerIndex >= 0 && playerIndex < GameRoom.MAX_PLAYERS) {
            playerShotsFiredArray[playerIndex]++;
        }
        if (owner == player) playerShotsFired++;
        else if (owner.isEnemy()) enemyShotsFired++;
        owner.markFired();
    }

    private void updateBullets(double dt) {
        Iterator<Bullet> iterator = bullets.iterator();
        while (iterator.hasNext()) {
            Bullet bullet = iterator.next();
            bullet.update(dt);
            boolean hit = !bullet.isActive();
            double firstImpact=Double.POSITIVE_INFINITY;
            Wall hitWall=null;Tank hitTank=null;
            for (Wall wall : walls) {
                double fraction=bullet.hitFraction(wall);
                if (!hit && fraction<firstImpact) {
                    firstImpact=fraction;hitWall=wall;
                }
            }
            for (int i = 0; i < tanks.size(); i++) {
                Tank target = tanks.get(i);
                double fraction=bullet.hitFraction(target);
                if (!hit && fraction<firstImpact) {
                    firstImpact=fraction;hitTank=target;hitWall=null;
                }
            }
            if(hitWall!=null){
                if(hitWall.takeDamage(bullet.getDamage())){wallsDestroyed++;playerWallsDestroyed[tanks.indexOf(bullet.getOwner())]++;}
                hit=true;
            }
            if(hitTank!=null){
                double appliedDamage=spawnProtection>0?0:hitTank.takeDamage(bullet.getDamage());
                if(!hitTank.isAlive())kills[tanks.indexOf(bullet.getOwner())]++;
                recordDamage(bullet.getOwner(),hitTank,appliedDamage);hit=true;
            }
            hit |= bullet.getX()<0 || bullet.getX()>getWidth() || bullet.getY()<0 || bullet.getY()>getHeight();
            if (hit) iterator.remove();
        }
        if (getAliveCount() <= 1) {
            for (Tank t : tanks) t.clearBoosts();
            powerUps.clear();
        }
    }

    private void recordDamage(Tank owner, Tank target, double appliedDamage) {
        int ownerIdx = tanks.indexOf(owner);
        int targetIdx = tanks.indexOf(target);
        if (ownerIdx >= 0 && ownerIdx < GameRoom.MAX_PLAYERS) {
            playerDamageDealt[ownerIdx] += appliedDamage;
            playerShotsHitArray[ownerIdx]++;
        }
        if (targetIdx >= 0 && targetIdx < GameRoom.MAX_PLAYERS) {
            playerDamageReceived[targetIdx] += appliedDamage;
        }
        if (owner == player) { damageDealt += appliedDamage; playerShotsHit++; }
        else if (owner.isEnemy()) { enemyDamageDealt += appliedDamage; enemyShotsHit++; }
        if (target == player) damageReceived += appliedDamage;
        else if (target == enemy) enemyDamageReceived += appliedDamage;
    }

    private void updatePowerUps(double dt) {
        powerUpSpawnTimer -= dt;
        if (powerUpSpawnTimer <= 0) {
            if (powerUps.size() < 2 && !spawnPowerUp()) powerUpSpawnTimer = 3;
            else powerUpSpawnTimer = 18;
        }

        Iterator<PowerUp> iterator = powerUps.iterator();
        while (iterator.hasNext()) {
            PowerUp powerUp = iterator.next();
            powerUp.update(dt);
            if (powerUp.isExpired()) {
                iterator.remove();
            } else {
                for (int i = 0; i < tanks.size(); i++) {
                    Tank tank = tanks.get(i);
                    if (tank.isAlive() && powerUp.touches(tank)) {
                        tank.applyPowerUp(powerUp.getType());
                        if (i < GameRoom.MAX_PLAYERS) playerPowerUpsArray[i]++;
                        if (tank == player) powerUpsCollected++;
                        else if (tank == enemy) enemyPowerUpsCollected++;
                        iterator.remove();
                        break;
                    }
                }
            }
        }
    }

    private boolean spawnPowerUp() {
        double[][] points = arena.powerUpPoints();
        int start = random.nextInt(points.length);
        for (int offset = 0; offset < points.length; offset++) {
            double[] point = points[(start + offset) % points.length];
            if (!isValidPowerUpPosition(point[0], point[1])) continue;
            boolean tooClose = false;
            for (Tank t : tanks) {
                if (t.isAlive() && Math.hypot(t.getX() - point[0], t.getY() - point[1]) < 105) {
                    tooClose = true;
                    break;
                }
            }
            if (tooClose) continue;
            PowerUpType type = PowerUpType.values()[random.nextInt(PowerUpType.values().length)];
            powerUps.add(new PowerUp(type, point[0], point[1]));
            return true;
        }
        return false;
    }

    List<Tank> getTanks() { return java.util.Collections.unmodifiableList(tanks); }
    List<Bullet> getBullets() { return java.util.Collections.unmodifiableList(bullets); }
    List<PowerUp> getPowerUps() { return java.util.Collections.unmodifiableList(powerUps); }
    Tank getTank(int index) { return (index >= 0 && index < tanks.size()) ? tanks.get(index) : null; }
    int getTankCount() { return tanks.size(); }
    int getAliveCount() {
        int count = 0;
        for (Tank t : tanks) if (t.isAlive()) count++;
        return count;
    }
    int getWinnerPlayerId() {
        int alive = 0;
        int survivor = 0;
        for (int i = 0; i < tanks.size(); i++) {
            if (tanks.get(i).isAlive()) {
                alive++;
                survivor = i + 1;
            }
        }
        return (alive == 1) ? survivor : 0;
    }
    void killPlayer(int playerIndex) {
        if (playerIndex >= 0 && playerIndex < tanks.size()) {
            Tank t = tanks.get(playerIndex);
            if (t.isAlive()) t.takeDamage(99999);
        }
    }
    double getPlayerFireTimer(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? fireTimers[index] : 0; }
    int getPlayerShotsFired(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? playerShotsFiredArray[index] : 0; }
    int getPlayerShotsHit(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? playerShotsHitArray[index] : 0; }
    int getPlayerPowerUpsCollected(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? playerPowerUpsArray[index] : 0; }
    double getPlayerDamageDealt(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? playerDamageDealt[index] : 0; }
    double getPlayerDamageReceived(int index) { return (index >= 0 && index < GameRoom.MAX_PLAYERS) ? playerDamageReceived[index] : 0; }
    String getTankBoostText(int index) {
        if (index < 0 || index >= tanks.size()) return "NONE";
        Tank t = tanks.get(index);
        StringBuilder text = new StringBuilder();
        for (PowerUpType boost : PowerUpType.values()) {
            double seconds = t.getBoostTime(boost);
            if (seconds <= 0) continue;
            if (text.length() > 0) text.append("   ");
            text.append(boost.getDisplayName()).append(' ').append(String.format("%.1f", seconds)).append('s');
        }
        return text.length() == 0 ? "NONE" : text.toString();
    }

    private boolean isValidPowerUpPosition(double x, double y) {
        if (x < 24 || x > getWidth() - 24 || y < 24 || y > getHeight() - 24) return false;
        return !collidesWithWalls(x, y);
    }

    private void updateWallEffects(double dt) {
        Iterator<Wall> iterator = walls.iterator();
        while (iterator.hasNext()) {
            Wall wall = iterator.next();
            wall.update(dt);
            // Retain stable wall indices for network snapshots. Destroyed walls do not collide.
        }
    }

    private static Color tankColor(TankType type, boolean enemy) {
        if (enemy) return switch (type) {
            case ASSAULT -> Color.web("#765d52");
            case SCOUT -> Color.web("#80594f");
            case GUARDIAN -> Color.web("#6e514c");
            case SNIPER -> Color.web("#795264");
        };
        return switch (type) {
            case ASSAULT -> Color.web("#78866a");
            case SCOUT -> Color.web("#5f9a8d");
            case GUARDIAN -> Color.web("#8c895f");
            case SNIPER -> Color.web("#77799b");
        };
    }

    private static void renderSpawnMarker(GraphicsContext graphics, double x, double y, Color color) {
        graphics.setStroke(color);
        graphics.setLineWidth(1);
        graphics.strokeOval(x - 36, y - 36, 72, 72);
        graphics.strokeLine(x - 44, y, x - 34, y);
        graphics.strokeLine(x + 34, y, x + 44, y);
        graphics.strokeLine(x, y - 44, x, y - 34);
        graphics.strokeLine(x, y + 34, x, y + 44);
    }

    private static void renderDestroyedMarker(GraphicsContext graphics, double x, double y) {
        graphics.setStroke(Color.web("#d77b62"));
        graphics.setLineWidth(3);
        graphics.strokeLine(x - 15, y - 15, x + 15, y + 15);
        graphics.strokeLine(x + 15, y - 15, x - 15, y + 15);
    }

    private static double angleDifference(double first, double second) {
        double difference = first - second;
        while (difference > Math.PI) difference -= Math.PI * 2;
        while (difference < -Math.PI) difference += Math.PI * 2;
        return difference;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
