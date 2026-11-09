package com.tankarena;

/** Baseline combat statistics and role for each selectable tank. */
enum TankType {
    ASSAULT("Balanced all-rounder", 100, 180, 20, 0.70, 500),
    SCOUT("Fast mobile tank", 70, 250, 14, 0.45, 520),
    GUARDIAN("Heavy defensive tank", 160, 125, 28, 1.00, 430),
    SNIPER("Long-range precision tank", 75, 145, 45, 1.50, 700);

    private final String role;
    private final double health;
    private final double speed;
    private final double damage;
    private final double fireCooldown;
    private final double bulletSpeed;
    private final double visualScale;
    private final double barrelLength;

    TankType(String role, double health, double speed, double damage, double fireCooldown, double bulletSpeed) {
        this.role = role;
        this.health = health;
        this.speed = speed;
        this.damage = damage;
        this.fireCooldown = fireCooldown;
        this.bulletSpeed = bulletSpeed;
        visualScale = switch (name()) {
            case "SCOUT" -> 0.88;
            case "GUARDIAN" -> 1.13;
            case "SNIPER" -> 0.96;
            default -> 1.0;
        };
        barrelLength = name().equals("SNIPER") ? 43 : name().equals("GUARDIAN") ? 33 : 37;
    }

    String getRole() { return role; }
    double getHealth() { return health; }
    double getSpeed() { return speed; }
    double getDamage() { return damage; }
    double getFireCooldown() { return fireCooldown; }
    double getBulletSpeed() { return bulletSpeed; }
    double getFireRate() { return 1 / fireCooldown; }
    double getVisualScale() { return visualScale; }
    double getBarrelLength() { return barrelLength; }

    TankType counterOpponent() {
        return switch (this) {
            case ASSAULT -> GUARDIAN;
            case SCOUT -> ASSAULT;
            case GUARDIAN -> SCOUT;
            case SNIPER -> ASSAULT;
        };
    }
}
