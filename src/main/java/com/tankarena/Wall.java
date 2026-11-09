package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import java.awt.geom.Line2D;

/** Rectangular cover, optionally breakable by tank projectiles. */
final class Wall {
    private static final double MAX_HEALTH = 60;
    private final double x;
    private final double y;
    private final double width;
    private final double height;
    private final boolean destructible;
    private double health;
    private double hitFlashRemaining;
    private double debrisRemaining;

    Wall(double x, double y, double width, double height) {
        this(x, y, width, height, false);
    }

    Wall(double x, double y, double width, double height, boolean destructible) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.destructible = destructible;
        health = destructible ? MAX_HEALTH : Double.POSITIVE_INFINITY;
    }

    boolean isDestructible() { return destructible; }
    boolean withinBounds(double w, double h) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(width) && Double.isFinite(height)
                && x >= 0 && y >= 0 && width > 0 && height > 0 && x + width <= w && y + height <= h;
    }
    double getX() { return x; }
    double getY() { return y; }
    double getWidth() { return width; }
    double getHeight() { return height; }
    boolean isDestroyed() { return destructible && health <= 0; }
    double getHealth() { return health; }
    void applyNetworkHealth(double health) {
        if (destructible) this.health = Math.max(0, Math.min(MAX_HEALTH, health));
    }
    boolean isDebrisComplete() { return debrisRemaining <= 0; }

    boolean takeDamage(double damage) {
        if (!destructible || isDestroyed()) return false;
        health = Math.max(0, health - damage);
        hitFlashRemaining = 0.16;
        if (isDestroyed()) debrisRemaining = 0.48;
        return isDestroyed();
    }

    void update(double dt) {
        hitFlashRemaining = Math.max(0, hitFlashRemaining - dt);
        debrisRemaining = Math.max(0, debrisRemaining - dt);
    }

    boolean intersects(double left, double top, double right, double bottom) {
        return !isDestroyed() && left < x + width && right > x && top < y + height && bottom > y;
    }

    boolean contains(double pointX, double pointY, double radius) {
        if (isDestroyed()) return false;
        double closestX = clamp(pointX, x, x + width);
        double closestY = clamp(pointY, y, y + height);
        double dx = pointX - closestX;
        double dy = pointY - closestY;
        return dx * dx + dy * dy <= radius * radius;
    }

    boolean blocksLine(double startX, double startY, double endX, double endY) {
        if (isDestroyed()) return false;
        if ((startX > x && startX < x + width && startY > y && startY < y + height)
                || (endX > x && endX < x + width && endY > y && endY < y + height)) return true;
        return Line2D.linesIntersect(startX, startY, endX, endY, x, y, x + width, y)
                || Line2D.linesIntersect(startX, startY, endX, endY, x + width, y, x + width, y + height)
                || Line2D.linesIntersect(startX, startY, endX, endY, x + width, y + height, x, y + height)
                || Line2D.linesIntersect(startX, startY, endX, endY, x, y + height, x, y);
    }

    void render(GraphicsContext graphics) {
        render(graphics,ArenaMap.TRAINING_GROUNDS);
    }

    void render(GraphicsContext graphics,ArenaMap map) { BattlefieldArtwork.wall(graphics,this,map); }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
