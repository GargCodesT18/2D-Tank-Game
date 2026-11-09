package com.tankarena;

import javafx.scene.paint.Color;

/** Manual simulation smoke checks for combat, selection, arenas, boosts, and cover. */
public final class GameplaySmokeCheck {
    private GameplaySmokeCheck() { }

    public static void main(String[] args) {
        checkTankClassesAndSelection();
        checkArenaLayoutsAndSpawning();
        checkMovementAndEnemyAi();
        checkPowerUps();
        checkDestructibleWalls();
        checkBulletsStatisticsAndVictory();
        checkDefeatAndRestart();
        System.out.println("Phase 4 gameplay smoke checks passed.");
    }

    private static void checkTankClassesAndSelection() {
        require(TankType.ASSAULT.getHealth() == 100 && TankType.ASSAULT.getSpeed() == 180
                        && TankType.ASSAULT.getDamage() == 20 && TankType.ASSAULT.getFireCooldown() == 0.70
                        && TankType.ASSAULT.getBulletSpeed() == 500,
                "Assault should use its configured baseline stats.");
        require(TankType.SCOUT.getHealth() == 70 && TankType.SCOUT.getSpeed() == 250
                        && TankType.SCOUT.getDamage() == 14 && TankType.SCOUT.getFireCooldown() == 0.45
                        && TankType.SCOUT.getBulletSpeed() == 520,
                "Scout should use its configured baseline stats.");
        require(TankType.GUARDIAN.getHealth() == 160 && TankType.GUARDIAN.getSpeed() == 125
                        && TankType.GUARDIAN.getDamage() == 28 && TankType.GUARDIAN.getFireCooldown() == 1.0
                        && TankType.GUARDIAN.getBulletSpeed() == 430,
                "Guardian should use its configured baseline stats.");
        require(TankType.SNIPER.getHealth() == 75 && TankType.SNIPER.getSpeed() == 145
                        && TankType.SNIPER.getDamage() == 45 && TankType.SNIPER.getFireCooldown() == 1.5
                        && TankType.SNIPER.getBulletSpeed() == 700,
                "Sniper should use its configured baseline stats.");

        GameWorld scoutMatch = new GameWorld(TankType.SCOUT, ArenaMap.CROSSFIRE);
        require(scoutMatch.getPlayerType() == TankType.SCOUT, "The selected tank should reach GameWorld.");
        require(scoutMatch.getEnemyType() == TankType.ASSAULT, "Scout should receive its configured counter opponent.");
        require(scoutMatch.getPlayerMaxHealth() == 70 && scoutMatch.getPlayerSpeed() == 250,
                "Selected tank health and speed should affect the match.");
        require(scoutMatch.getPlayerFireCooldown() == 0.45, "Selected tank cooldown should affect the match.");
    }

    private static void checkArenaLayoutsAndSpawning() {
        GameWorld training = new GameWorld(TankType.ASSAULT, TankType.GUARDIAN, ArenaMap.TRAINING_GROUNDS, false);
        GameWorld fortress = new GameWorld(TankType.ASSAULT, TankType.GUARDIAN, ArenaMap.FORTRESS, false);
        GameWorld crossfire = new GameWorld(TankType.ASSAULT, TankType.GUARDIAN, ArenaMap.CROSSFIRE, false);
        require(training.getRemainingWallCount() != fortress.getRemainingWallCount(),
                "Fortress should load a different obstacle layout.");
        require(training.hasLineOfSight() && !fortress.hasLineOfSight(),
                "Arena layouts should change sight lines and cover.");
        require(training.getArenaName().equals(ArenaMap.TRAINING_GROUNDS.getName())
                        && crossfire.getArenaName().equals(ArenaMap.CROSSFIRE.getName()),
                "Each selected arena should load its own identity.");

        double[][] candidates = {{500, 310}, {500, 95}, {500, 525}, {335, 310}, {665, 310},
                {310, 90}, {690, 90}, {310, 530}, {690, 530}, {130, 310}, {870, 310}};
        for (GameWorld world : new GameWorld[]{training, fortress, crossfire}) {
            boolean safeCandidateExists = false;
            for (double[] candidate : candidates) {
                if (world.hasPowerUpSpawnPoint(candidate[0], candidate[1])) safeCandidateExists = true;
            }
            require(safeCandidateExists, "Every arena should have at least one valid power-up location.");
        }
        tick(training, 17, false, false, false, false, 800, 310, false);
        require(training.getPowerUpCount() > 0, "Power-ups should spawn on the periodic schedule.");
        PowerUp spawned = training.getPowerUpAt(0);
        require(training.hasPowerUpSpawnPoint(spawned.getX(), spawned.getY()),
                "A spawned power-up should be inside the arena and outside obstacles.");
    }

    private static void checkMovementAndEnemyAi() {
        GameWorld world = new GameWorld();
        double startX = world.getPlayerX();
        require(world.getPlayerSpeed() != world.getEnemySpeed(), "Different tank types should have different speeds.");
        require(world.hasLineOfSight(), "Training grounds should have an open spawn sight line.");
        tick(world, 1.0, false, false, false, true, startX + 100, world.getPlayerY(), false);
        require(world.getPlayerX() > startX, "WASD movement should move the player.");

        world.reset();
        tick(world, 1.0, true, false, false, false, 500, 300, false);
        tick(world, 1.0, false, false, false, true, 500, 300, false);
        require(world.getPlayerX() < 205, "The player should stop at an indestructible wall.");

        world.reset();
        tick(world, 5.0, true, false, false, false, 500, 300, false);
        require(world.getPlayerY() >= 22, "The player should remain inside the arena boundary.");

        world.reset();
        double enemyStartX = world.getEnemyX();
        tick(world, 2.0, false, false, false, false, 105, 310, false);
        require(world.getEnemyX() < enemyStartX - 1, "The enemy AI should continue to approach the player.");
    }

    private static void checkPowerUps() {
        Tank scout = new Tank(100, 100, TankType.SCOUT, Color.GREEN, false);
        require(new PowerUp(PowerUpType.SPEED, 100, 100).touches(scout), "Power-ups should collect on tank contact.");
        scout.applyPowerUp(PowerUpType.SPEED);
        require(scout.effectiveSpeed() == 350, "Speed boost should raise speed by 40 percent.");
        scout.applyPowerUp(PowerUpType.DAMAGE);
        require(scout.effectiveDamage() == 21, "Damage boost should raise outgoing damage by 50 percent.");
        scout.applyPowerUp(PowerUpType.RAPID_FIRE);
        require(scout.effectiveCooldown() == 0.225, "Rapid fire should halve firing cooldown.");
        scout.applyPowerUp(PowerUpType.SHIELD);
        require(scout.takeDamage(20) == 10, "Shield should reduce incoming damage by half.");
        scout.updateEffects(5.0);
        require(scout.effectiveSpeed() == 250 && scout.effectiveDamage() == 14
                        && scout.effectiveCooldown() == 0.45 && !scout.hasBoost(PowerUpType.SHIELD),
                "Temporary effects should expire back to tank base stats.");

        scout.takeDamage(40);
        double beforeRepair = scout.getHealth();
        scout.applyPowerUp(PowerUpType.REPAIR);
        require(scout.getHealth() == Math.min(scout.getMaxHealth(), beforeRepair + 30),
                "Repair should restore up to 30 health without exceeding the tank maximum.");
        scout.applyPowerUp(PowerUpType.REPAIR);
        require(scout.getHealth() == scout.getMaxHealth(), "Repair should cap at maximum health.");
        scout.applyPowerUp(PowerUpType.SHIELD);
        scout.takeDamage(1000);
        require(!scout.isAlive() && !scout.hasBoost(PowerUpType.SHIELD),
                "Death should clear temporary effects.");
    }

    private static void checkDestructibleWalls() {
        Wall reinforced = new Wall(20, 20, 40, 40);
        require(!reinforced.takeDamage(1000) && reinforced.intersects(25, 25, 30, 30),
                "Indestructible barriers should keep blocking movement.");

        Wall crate = new Wall(20, 20, 40, 40, true);
        require(crate.intersects(25, 25, 30, 30) && crate.blocksLine(0, 40, 100, 40),
                "Destructible cover should block tanks and projectiles initially.");
        require(!crate.takeDamage(45) && crate.getHealth() == 15,
                "Destructible cover should lose health when hit.");
        require(crate.takeDamage(15), "A zero-health wall should report destruction.");
        require(!crate.intersects(25, 25, 30, 30) && !crate.contains(25, 25, 2)
                        && !crate.blocksLine(0, 40, 100, 40),
                "Destroyed cover should stop blocking movement and shots.");

        GameWorld crossfire = new GameWorld(TankType.ASSAULT, TankType.GUARDIAN,
                ArenaMap.CROSSFIRE, false);
        int originalWalls = crossfire.getRemainingWallCount();
        tick(crossfire, 8, false, false, false, false, 895, 310, true);
        require(crossfire.getWallsDestroyed() > 0 && crossfire.getRemainingWallCount() < originalWalls,
                "Player shots should destroy map barricades and remove them after debris fades.");
    }

    private static void checkBulletsStatisticsAndVictory() {
        GameWorld world = new GameWorld(false);
        double playerHp = world.getPlayerHealth();
        for (int i = 0; i < 1200 && world.isEnemyAlive(); i++) {
            tick(world, 0.01, false, false, false, false, world.getEnemyX(), world.getEnemyY(), true);
        }
        require(!world.isEnemyAlive(), "Repeated player fire should destroy the target tank.");
        require(world.getPlayerDamageDealt() >= 160 && world.getPlayerShotsHit() >= 8,
                "Damage and successful shots should use actual tank stats.");
        require(world.getPowerUpsCollected() == 0, "Power-up collection statistics should start at zero.");
    }

    private static void checkDefeatAndRestart() {
        GameWorld world = new GameWorld();
        for (int i = 0; i < 1200 && world.isPlayerAlive(); i++) {
            tick(world, 0.01, false, false, false, false, 895, 310, false);
        }
        require(world.getPlayerHealth() < world.getPlayerMaxHealth(), "Enemy fire should damage the player tank.");
        int walls = world.getRemainingWallCount();
        world.reset();
        require(world.isPlayerAlive() && world.isEnemyAlive(), "Restart should restore both tanks.");
        require(world.getPlayerHealth() == world.getPlayerMaxHealth(), "Restart should restore the selected tank's health.");
        require(world.getBulletCount() == 0 && world.getPowerUpCount() == 0,
                "Restart should clear bullets and power-ups.");
        require(world.getRemainingWallCount() == walls && world.getWallsDestroyed() == 0,
                "Restart should recreate the selected map and reset wall statistics.");
        require(world.getPlayerType() == TankType.ASSAULT && world.getEnemyType() == TankType.GUARDIAN,
                "Restart should retain the match tank configuration.");
    }

    private static void tick(GameWorld world, double seconds, boolean up, boolean down,
                             boolean left, boolean right, double aimX, double aimY, boolean fire) {
        int steps = Math.max(1, (int) Math.ceil(seconds / 0.01));
        double step = seconds / steps;
        for (int i = 0; i < steps; i++) {
            world.update(step, up, down, left, right, aimX, aimY, fire);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
