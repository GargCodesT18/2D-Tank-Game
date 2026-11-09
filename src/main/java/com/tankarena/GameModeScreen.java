package com.tankarena;

import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.VBox;

/** Simple choice between the existing campaign and local TCP play. */
final class GameModeScreen {
    private final SceneManager scenes;
    GameModeScreen(SceneManager scenes) { this.scenes = scenes; }

    Parent getView() {
        BorderPane root = ScreenLayout.create("GAME MODE", "CHOOSE YOUR DEPLOYMENT");
        VBox choices = new VBox(14);
        choices.setAlignment(Pos.CENTER);
        choices.setMaxWidth(440);
        Label intro = new Label("SELECT A MODE TO ENTER THE ARENA");
        intro.getStyleClass().add("eyebrow");
        Button single = button("SINGLE PLAYER", "button-primary");
        single.setOnAction(e -> {
            scenes.playSoundEffect("click");
            scenes.showGarage();
        });
        Button multiplayer = button("MULTIPLAYER (2–6 PLAYERS)", "button-secondary");
        multiplayer.setOnAction(e -> {
            scenes.playSoundEffect("click");
            scenes.showNetworkLobby();
        });
        choices.getChildren().addAll(intro, single, multiplayer);
        root.setCenter(choices);
        root.setBottom(ScreenLayout.footer(scenes, "MODE SELECTION"));
        return root;
    }

    private static Button button(String text, String style) {
        Button button = new Button(text);
        button.getStyleClass().addAll("menu-button", style);
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }
}
