package com.tankarena;

import javafx.scene.paint.Color;

/** The same identity colors are used by tanks, lobby cards, scoreboard and minimap. */
final class PlayerPalette {
    private static final String[] COLORS = {"#e1b65d", "#e47868", "#66c890", "#6aaef0", "#bd91ec", "#64d6db"};
    static Color color(int slot) { return Color.web(css(slot)); }
    static String css(int slot) {
        if (slot < 0 || slot >= COLORS.length) throw new IllegalArgumentException("Invalid player slot");
        return COLORS[slot];
    }
    private PlayerPalette() { }
}
