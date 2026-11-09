package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;

/** A tank's position, orientation, movement, health, and drawing. */
final class Tank {
    static final double WIDTH = 46;
    static final double HEIGHT = 36;

    private final double maxHealth;
    private final double movementSpeed;
    private final double baseDamage;
    private final double fireCooldown;
    private final double bulletSpeed;
    private final TankType type;
    private final Color bodyColor;
    private final boolean enemy;
    private boolean identityColors;
    void useIdentityColors() { identityColors=true; }
    private double x;
    private double y;
    private double bodyAngle;
    private double turretAngle;
    private double health;
    private double hitFlashRemaining;
    private double muzzleFlashRemaining;
    private double destructionRemaining;
    private double treadPhase;
    private double secondsSinceDamage;
    private boolean regenerating;
    boolean isRegenerating() { return regenerating; }

    /** Called only by the authoritative simulation, never by presentation/effect updates. */
    void updateRegeneration(double dt, RegenerationRules rules) {
        regenerating = false;
        if (!alive) return;
        double before = secondsSinceDamage;
        secondsSinceDamage = Math.min(rules.delaySeconds() + 1, before + dt);
        double eligible = Math.max(0, dt - Math.max(0, rules.delaySeconds() - before));
        double cap = maxHealth * rules.capFraction();
        if (eligible > 0 && health < cap) {
            health = Math.min(cap, health + maxHealth * rules.fractionPerSecond() * eligible);
            regenerating = true;
        }
    }
    private final EnumMap<PowerUpType, Double> activeBoosts = new EnumMap<>(PowerUpType.class);
    private boolean alive = true;

    Tank(double x, double y, double maxHealth, double movementSpeed, Color bodyColor, boolean enemy) {
        this(x, y, TankType.ASSAULT, maxHealth, movementSpeed, 20, 0.70, 500, bodyColor, enemy);
    }

    Tank(double x, double y, TankType type, Color bodyColor, boolean enemy) {
        this(x, y, type, type.getHealth(), type.getSpeed(), type.getDamage(),
                type.getFireCooldown(), type.getBulletSpeed(), bodyColor, enemy);
    }

    private Tank(double x, double y, TankType type, double maxHealth, double movementSpeed,
                 double damage, double fireCooldown, double bulletSpeed, Color bodyColor, boolean enemy) {
        this.x = x;
        this.y = y;
        this.type = type;
        this.maxHealth = maxHealth;
        this.movementSpeed = movementSpeed;
        baseDamage = damage;
        this.fireCooldown = fireCooldown;
        this.bulletSpeed = bulletSpeed;
        this.health = maxHealth;
        this.bodyColor = bodyColor;
        this.enemy = enemy;
    }

    double getX() { return x; }
    double getY() { return y; }
    double getBodyAngle() { return bodyAngle; }
    double getTurretAngle() { return turretAngle; }
    double getHealth() { return health; }
    double getMaxHealth() { return maxHealth; }
    double getMovementSpeed() { return effectiveSpeed(); }
    double getBaseMovementSpeed() { return movementSpeed; }
    double getBaseDamage() { return baseDamage; }
    double getBulletSpeed() { return bulletSpeed; }
    double getBaseFireCooldown() { return fireCooldown; }
    TankType getType() { return type; }
    Color getColor() { return bodyColor; }
    boolean isAlive() { return alive; }
    boolean isDestructionComplete() { return destructionRemaining <= 0; }
    boolean isEnemy() { return enemy; }

    double effectiveSpeed() {
        return movementSpeed * (activeBoosts.containsKey(PowerUpType.SPEED) ? 1.4 : 1.0);
    }

    double effectiveDamage() {
        return baseDamage * (activeBoosts.containsKey(PowerUpType.DAMAGE) ? 1.5 : 1.0);
    }

    double effectiveCooldown() {
        return fireCooldown * (activeBoosts.containsKey(PowerUpType.RAPID_FIRE) ? 0.5 : 1.0);
    }

    double getBoostTime(PowerUpType boost) { return activeBoosts.getOrDefault(boost, 0.0); }
    boolean hasBoost(PowerUpType boost) { return activeBoosts.containsKey(boost); }
    void clearBoosts() { activeBoosts.clear(); }

    double applyPowerUp(PowerUpType powerUp) {
        if (!alive) return 0;
        if (powerUp == PowerUpType.REPAIR) {
            regenerating = false;
            double repaired = Math.min(30, maxHealth - health);
            health += repaired;
            activeBoosts.put(PowerUpType.REPAIR, powerUp.getDuration());
            return repaired;
        }
        activeBoosts.put(powerUp, powerUp.getDuration());
        return 0;
    }

    void moveTo(double x, double y) {
        treadPhase=(treadPhase+Math.hypot(x-this.x,y-this.y))%6;
        this.x = x;
        this.y = y;
    }

    void applyNetworkState(double x, double y, double bodyAngle, double turretAngle, double health,
                           double[] boostSeconds) {
        double previousHealth = this.health;
        treadPhase=(treadPhase+Math.hypot(x-this.x,y-this.y))%6;
        if (alive && health <= 0) destructionRemaining = 0.82;
        if (health < this.health) hitFlashRemaining = 0.18;
        this.x = x;
        this.y = y;
        this.bodyAngle = bodyAngle;
        this.turretAngle = turretAngle;
        this.health = Math.max(0, Math.min(maxHealth, health));
        alive = this.health > 0;
        activeBoosts.clear();
        PowerUpType[] types = PowerUpType.values();
        for (int i = 0; i < Math.min(types.length, boostSeconds.length); i++)
            if (boostSeconds[i] > 0) activeBoosts.put(types[i], boostSeconds[i]);
        // Feedback observes accepted health changes; clients never advance the healing clock.
        regenerating = alive && this.health > previousHealth && !hasBoost(PowerUpType.REPAIR);
    }

    void faceBody(double angle) { bodyAngle = angle; }

    void turnBodyToward(double angle, double maxTurnRadians) {
        bodyAngle = normalizeAngle(bodyAngle + Math.max(-maxTurnRadians,
                Math.min(maxTurnRadians, normalizeAngle(angle - bodyAngle))));
    }

    void aimAt(double targetX, double targetY) {
        turretAngle = Math.atan2(targetY - y, targetX - x);
    }

    void turnTurretToward(double targetAngle, double maxTurnRadians) {
        double difference = normalizeAngle(targetAngle - turretAngle);
        turretAngle += Math.max(-maxTurnRadians, Math.min(maxTurnRadians, difference));
        turretAngle = normalizeAngle(turretAngle);
    }

    void markFired() {
        muzzleFlashRemaining = 0.11;
    }

    void updateEffects(double deltaSeconds) {
        hitFlashRemaining = Math.max(0, hitFlashRemaining - deltaSeconds);
        muzzleFlashRemaining = Math.max(0, muzzleFlashRemaining - deltaSeconds);
        destructionRemaining = Math.max(0, destructionRemaining - deltaSeconds);
        Iterator<Map.Entry<PowerUpType, Double>> iterator = activeBoosts.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<PowerUpType, Double> boost = iterator.next();
            double remaining = boost.getValue() - deltaSeconds;
            if (remaining <= 0) iterator.remove();
            else boost.setValue(remaining);
        }
    }

    double takeDamage(double damage) {
        if (!alive) return 0;
        if (!Double.isFinite(damage) || damage < 0) throw new IllegalArgumentException("Invalid damage");
        if (damage == 0) return 0;
        double actualDamage = activeBoosts.containsKey(PowerUpType.SHIELD) ? damage * 0.5 : damage;
        double healthBefore = health;
        health = Math.max(0, health - actualDamage);
        secondsSinceDamage = 0;
        regenerating = false;
        alive = health > 0;
        hitFlashRemaining = 0.18;
        if (!alive) {
            destructionRemaining = 0.82;
            activeBoosts.clear();
        }
        return healthBefore - health;
    }

    boolean overlaps(double centerX, double centerY, double halfWidth, double halfHeight) {
        return x - WIDTH / 2 < centerX + halfWidth
                && x + WIDTH / 2 > centerX - halfWidth
                && y - HEIGHT / 2 < centerY + halfHeight
                && y + HEIGHT / 2 > centerY - halfHeight;
    }

    void render(GraphicsContext graphics, boolean enemy) {
        graphics.save();graphics.translate(x,y);graphics.scale(type.getVisualScale(),type.getVisualScale());
        TankArtwork.draw(graphics,type,bodyColor,0,0,bodyAngle,turretAngle,muzzleFlashRemaining/.11,hitFlashRemaining,health/maxHealth,treadPhase);
        if(muzzleFlashRemaining>0) {
            graphics.rotate(Math.toDegrees(turretAngle));double muzzle=type.getBarrelLength()+3;
            graphics.setGlobalAlpha(muzzleFlashRemaining/.11);graphics.setFill(Color.rgb(255,184,67,.65));
            graphics.fillPolygon(new double[]{muzzle-4,muzzle+13,muzzle+4,muzzle+19,muzzle+4,muzzle+13},new double[]{0,-9,-3,0,3,9},6);
            graphics.setFill(Color.web("#fff7cf"));graphics.fillOval(muzzle-3,-3,12,6);
        }
        graphics.restore();renderHealthBar(graphics,enemy);
    }
    void renderDestruction(GraphicsContext graphics) {
        if (destructionRemaining <= 0) return;
        double progress = 1 - destructionRemaining / 0.82;
        double radius = 12 + progress * 42;
        double alpha = Math.max(0, 1 - progress);
        graphics.setFill(Color.rgb(255, 205, 112, alpha * 0.72));
        graphics.fillOval(x - radius, y - radius, radius * 2, radius * 2);
        graphics.setStroke(Color.rgb(255, 235, 177, alpha));
        graphics.setLineWidth(3 * alpha + 0.5);
        graphics.strokeOval(x - radius * 0.68, y - radius * 0.68, radius * 1.36, radius * 1.36);
        graphics.setStroke(Color.rgb(224, 120, 74, alpha));
        graphics.setLineWidth(2);
        for (int spark = 0; spark < 8; spark++) {
            double angle = spark * Math.PI / 4;
            double inner = radius * 0.45;
            double outer = radius * (0.85 + (spark % 2) * 0.12);
            graphics.strokeLine(x + Math.cos(angle) * inner, y + Math.sin(angle) * inner,
                    x + Math.cos(angle) * outer, y + Math.sin(angle) * outer);
        }
    }

    private void renderHealthBar(GraphicsContext graphics, boolean enemy) {
        double barWidth = 54;
        double barY = y - 34;
        graphics.setFill(Color.rgb(8, 13, 13, 0.85));
        graphics.fillRoundRect(x - barWidth / 2, barY, barWidth, 6, 3, 3);
        graphics.setFill(identityColors ? bodyColor : enemy ? Color.web("#c76d59") : Color.web("#c5a45e"));
        graphics.fillRoundRect(x - barWidth / 2, barY, barWidth * health / maxHealth, 6, 3, 3);
    }

    private static double normalizeAngle(double angle) {
        while (angle > Math.PI) angle -= Math.PI * 2;
        while (angle < -Math.PI) angle += Math.PI * 2;
        return angle;
    }
}
