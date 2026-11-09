package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A simple straight moving projectile fired by one tank. */
final class Bullet {
    private static final double DEFAULT_SPEED = 520;
    private static final double RADIUS = 4;
    private static final double MAX_LIFETIME = 3.0;

    private final Tank owner;
    private final double directionX;
    private final double directionY;
    private final double damage;
    private final double speed;
    private double x;
    private double y;
    private double previousX;
    private double previousY;
    private boolean active = true;
    private double lifetimeRemaining = MAX_LIFETIME;

    Bullet(Tank owner, double x, double y, double angle, double damage) {
        this(owner, x, y, angle, damage, DEFAULT_SPEED);
    }

    Bullet(Tank owner, double x, double y, double angle, double damage, double speed) {
        this.owner = owner;
        this.x = x;
        this.y = y;
        previousX = x;
        previousY = y;
        directionX = Math.cos(angle);
        directionY = Math.sin(angle);
        this.damage = damage;
        this.speed = speed;
    }

    Tank getOwner() { return owner; }
    double getDamage() { return damage; }
    double getX() { return x; }
    double getY() { return y; }
    double getAngle() { return Math.atan2(directionY, directionX); }
    boolean isActive() { return active; }
    void deactivate() { active = false; }

    void update(double deltaSeconds) {
        previousX = x;
        previousY = y;
        x += directionX * speed * deltaSeconds;
        y += directionY * speed * deltaSeconds;
        lifetimeRemaining -= deltaSeconds;
        if (lifetimeRemaining <= 0) active = false;
    }

    void render(GraphicsContext graphics) {
        Color color = owner.getColor().brighter();
        graphics.setStroke(color.deriveColor(0,1,1,0.35));
        graphics.setLineWidth(3);
        graphics.strokeLine(previousX, previousY, x, y);
        graphics.setFill(color);
        graphics.fillOval(x - RADIUS, y - RADIUS, RADIUS * 2, RADIUS * 2);
        graphics.setFill(Color.rgb(255, 239, 184, 0.3));
        graphics.fillOval(x - RADIUS * 2, y - RADIUS * 2, RADIUS * 4, RADIUS * 4);
    }

    boolean hits(Wall wall) {
        return Double.isFinite(hitFraction(wall));
    }

    boolean hits(Tank tank) {
        return Double.isFinite(hitFraction(tank));
    }

    double hitFraction(Wall wall) {
        return wall.isDestroyed()?Double.POSITIVE_INFINITY:segmentFraction(wall.getX()-RADIUS,wall.getY()-RADIUS,
                wall.getX()+wall.getWidth()+RADIUS,wall.getY()+wall.getHeight()+RADIUS);
    }
    double hitFraction(Tank tank) {
        return tank==owner || !tank.isAlive()?Double.POSITIVE_INFINITY:
                segmentFraction(tank.getX()-Tank.WIDTH/2-RADIUS,tank.getY()-Tank.HEIGHT/2-RADIUS,
                        tank.getX()+Tank.WIDTH/2+RADIUS,tank.getY()+Tank.HEIGHT/2+RADIUS);
    }
    /** Swept projectile against an expanded rectangle; returns the earliest impact within this tick. */
    private double segmentFraction(double left,double top,double right,double bottom) {
        double enter=0,exit=1,dx=x-previousX,dy=y-previousY;
        if(Math.abs(dx)<1e-12){if(previousX<left || previousX>right)return Double.POSITIVE_INFINITY;}
        else {double a=(left-previousX)/dx,b=(right-previousX)/dx;enter=Math.max(enter,Math.min(a,b));exit=Math.min(exit,Math.max(a,b));}
        if(Math.abs(dy)<1e-12){if(previousY<top || previousY>bottom)return Double.POSITIVE_INFINITY;}
        else {double a=(top-previousY)/dy,b=(bottom-previousY)/dy;enter=Math.max(enter,Math.min(a,b));exit=Math.min(exit,Math.max(a,b));}
        return enter<=exit?enter:Double.POSITIVE_INFINITY;
    }
}
