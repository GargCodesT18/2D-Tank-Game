package com.tankarena;

import javafx.application.Application;
import javafx.stage.Stage;

/** Configures the primary window and opens the main menu. */
public final class GameApplication extends Application {
    @Override
    public void start(Stage stage) {
        stage.setTitle("Tank Arena | Command Center");
        stage.setMinWidth(900);
        stage.setMinHeight(600);
        stage.setWidth(1280);
        stage.setHeight(800);
        SceneManager sceneManager = new SceneManager(stage);
        stage.setOnCloseRequest(event -> {
            sceneManager.closeMultiplayer();
            sceneManager.closeAudio();
        });
        sceneManager.showMainMenu();
        stage.show();
    }
}
