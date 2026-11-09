package com.tankarena;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;

/** Quick reference for the planned game controls. */
public final class HowToPlayScreen {
    private final SceneManager sceneManager;
    public HowToPlayScreen(SceneManager sceneManager) { this.sceneManager = sceneManager; }

    public Parent getView() {
        BorderPane root = ScreenLayout.create("FIELD MANUAL", "HOW TO PLAY  /  CONTROL REFERENCE");
        GridPane instructions = new GridPane();
        instructions.setPadding(new Insets(36, 90, 36, 90));
        instructions.setHgap(24);
        instructions.setVgap(18);
        String[][] entries = {
                {"01", "MOVEMENT", "W / A / S / D", "Navigate your tank across the battlefield."},
                {"02", "AIM", "MOUSE", "Move the cursor to line up your shot."},
                {"03", "FIRE", "LEFT MOUSE BUTTON", "Fire your main weapon."},
                {"04", "PAUSE", "ESC / PAUSE", "Solo simulation stops. Multiplayer options keep the service running."},
                {"05", "SKIRMISH", "GARAGE", "Choose Easy, Normal or Hard and one to five hostile tanks."},
                {"06", "SUPPLIES", "DRIVE OVER PICKUP", "Collect real shield, repair, damage, speed and reload boosts."},
                {"07", "RECOVERY", "BREAK CONTACT", "After 6 seconds without damage, recover 3% maximum HP per second up to 70%. Repairs can restore full health."}
        };
        for (int i = 0; i < entries.length; i++) {
            Label number = new Label(entries[i][0]); number.getStyleClass().add("accent-text");
            Label heading = new Label(entries[i][1]); heading.getStyleClass().add("eyebrow");
            Label keys = new Label(entries[i][2]); keys.getStyleClass().add("key-label");
            Label description = new Label(entries[i][3]); description.getStyleClass().add("muted-text");
            description.setWrapText(true);description.setMaxWidth(280);
            instructions.add(number, 0, i);
            instructions.add(heading, 1, i);
            instructions.add(keys, 2, i);
            instructions.add(description, 3, i);
        }
        javafx.scene.control.ScrollPane scroll=new javafx.scene.control.ScrollPane(instructions);scroll.setFitToWidth(true);scroll.getStyleClass().add("menu-scroll");root.setCenter(scroll);
        root.setBottom(ScreenLayout.footer(sceneManager, "TACTICAL COMBAT CONTROLS"));
        return root;
    }
}
