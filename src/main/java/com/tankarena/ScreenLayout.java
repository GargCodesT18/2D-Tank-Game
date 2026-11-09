package com.tankarena;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Shared layout for secondary screens. */
final class ScreenLayout {
    private ScreenLayout() { }

    static BorderPane create(String title, String section) {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("screen");
        VBox heading = new VBox(5, new Label(section), new Label(title));
        heading.getStyleClass().add("screen-heading");
        heading.getChildren().get(0).getStyleClass().add("eyebrow");
        heading.getChildren().get(1).getStyleClass().add("section-title");
        heading.setPadding(new Insets(32, 50, 16, 50));
        root.setTop(heading);
        return root;
    }

    static Button backButton(SceneManager sceneManager) {
        Button back = new Button("←   BACK TO MENU");
        back.getStyleClass().addAll("menu-button", "button-secondary", "back-button");
        back.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showMainMenu();
        });
        return back;
    }

    static Button backButton(Runnable action, String label) {
        Button back = new Button(label);
        back.getStyleClass().addAll("menu-button", "button-secondary", "back-button");
        back.setOnAction(event -> action.run());
        return back;
    }

    static HBox footer(SceneManager sceneManager, String status) {
        return footer(backButton(sceneManager), status);
    }

    static HBox footer(Button actionButton, String status) {
        HBox footer = new HBox(new Label(status), new Region(), actionButton);
        footer.getStyleClass().add("screen-footer");
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.setSpacing(18);
        HBox.setHgrow(footer.getChildren().get(1), javafx.scene.layout.Priority.ALWAYS);
        return footer;
    }
}
