package com.tankarena;

import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** A collectible marker with a short lifetime and a recognizable primitive icon. */
final class PowerUp {
    private static final double LIFETIME = 24;
    private final PowerUpType type;
    private final double x;
    private final double y;
    private double age;

    PowerUp(PowerUpType type, double x, double y) {
        this.type = type;
        this.x = x;
        this.y = y;
    }

    PowerUpType getType() { return type; }
    double getX() { return x; }
    double getY() { return y; }
    boolean isExpired() { return age >= LIFETIME; }

    void update(double dt) { age += dt; }

    boolean touches(Tank tank) {
        return tank.isAlive() && Math.hypot(tank.getX() - x, tank.getY() - y) < 27;
    }

    void render(GraphicsContext graphics) {
        double pulse = 1 + Math.sin(age * 5) * 0.08;
        double radius = 15 * pulse;
        Color color = colorFor(type);
        graphics.setFill(Color.rgb(8, 14, 14, 0.72));
        graphics.fillOval(x - 19, y - 19, 38, 38);
        graphics.setStroke(color);
        graphics.setLineWidth(2);
        graphics.strokeOval(x - radius, y - radius, radius * 2, radius * 2);
        graphics.setFill(color);
        switch (type) {
            case SHIELD -> {
                graphics.setStroke(color);
                graphics.setLineWidth(3);
                graphics.strokeArc(x - 8, y - 9, 16, 19, 25, 130, javafx.scene.shape.ArcType.OPEN);
                graphics.strokeLine(x - 7, y + 4, x, y + 9);
                graphics.strokeLine(x, y + 9, x + 7, y + 4);
            }
            case SPEED -> {
                graphics.fillPolygon(new double[]{x + 2, x - 7, x - 1, x - 3, x + 8, x + 1, x + 3},
                        new double[]{y - 10, y + 1, y + 1, y + 10, y - 2, y - 2, y - 10}, 7);
            }
            case REPAIR -> {
                graphics.fillRoundRect(x - 3, y - 9, 6, 18, 2, 2);
                graphics.fillRoundRect(x - 9, y - 3, 18, 6, 2, 2);
            }
            case DAMAGE -> {
                graphics.fillPolygon(new double[]{x, x - 7, x - 4, x - 2, x + 4, x + 7},
                        new double[]{y - 10, y + 1, y + 7, y + 1, y + 8, y - 1}, 6);
            }
            case RAPID_FIRE -> {
                graphics.fillRoundRect(x - 8, y - 3, 15, 6, 2, 2);
                graphics.fillOval(x + 5, y - 2, 5, 4);
                graphics.strokeLine(x - 6, y + 6, x + 4, y + 6);
            }
        }
    }

    private static Color colorFor(PowerUpType type) {
        return switch (type) {
            case SHIELD -> Color.web("#75bad1");
            case SPEED -> Color.web("#dfc768");
            case REPAIR -> Color.web("#82c78b");
            case DAMAGE -> Color.web("#e18b67");
            case RAPID_FIRE -> Color.web("#da9ac5");
        };
    }
}
