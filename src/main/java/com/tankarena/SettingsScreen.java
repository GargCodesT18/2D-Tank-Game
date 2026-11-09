package com.tankarena;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

/** Persistent settings expose only controls backed by actual application behavior. */
public final class SettingsScreen {
    private final SceneManager sceneManager;
    public SettingsScreen(SceneManager sceneManager) { this.sceneManager = sceneManager; }

    public Parent getView() {
        BorderPane root = ScreenLayout.create("SYSTEM CONFIGURATION", "SETTINGS  /  LOCAL PREFERENCES");
        VBox panel = new VBox(16);
        panel.setPadding(new Insets(32));
        panel.getStyleClass().add("panel");
        panel.setMaxWidth(620);
        String[] labels = {"Sound effects", "Background music", "Fullscreen"};
        CheckBox[] controls = new CheckBox[labels.length];
        for (int i = 0; i < labels.length; i++) {
            HBox row = new HBox(new Label(labels[i]), new javafx.scene.layout.Region());
            row.getStyleClass().add("setting-row");
            HBox.setHgrow(row.getChildren().get(1), javafx.scene.layout.Priority.ALWAYS);
            CheckBox control = new CheckBox("ON");
            control.setSelected(i == 0 ? sceneManager.areSoundEffectsEnabled()
                    : i == 1 ? sceneManager.isMusicEnabled() : sceneManager.isFullscreen());
            control.setText(control.isSelected() ? "ON" : "OFF");
            final int setting = i;
            control.setOnAction(event -> {
                control.setText(control.isSelected() ? "ON" : "OFF");
                if (setting == 0) sceneManager.setSoundEffectsEnabled(control.isSelected());
                else if (setting == 1) sceneManager.setMusicEnabled(control.isSelected());
            });
            controls[i] = control;
            row.getChildren().add(control);
            panel.getChildren().add(row);
        }
        CheckBox motion=new CheckBox("Reduced motion / instant menu transitions");motion.setSelected(sceneManager.isReducedMotion());
        motion.setOnAction(e->sceneManager.setReducedMotion(motion.isSelected()));panel.getChildren().add(motion);
        javafx.scene.control.ComboBox<GraphicsQuality> quality=new javafx.scene.control.ComboBox<>();quality.getItems().setAll(GraphicsQuality.values());quality.setValue(sceneManager.getGraphicsQuality());
        quality.setOnAction(e->sceneManager.setGraphicsQuality(quality.getValue()));panel.getChildren().add(new HBox(18,new Label("Effects quality / particle and track budget"),quality));
        CheckBox shake=new CheckBox("Camera shake / cannon and impact feedback");shake.setSelected(sceneManager.isCameraShake());
        shake.setOnAction(e->sceneManager.setCameraShake(shake.isSelected()));panel.getChildren().add(shake);
        String[] volumeKeys={"masterVolume","musicVolume","effectsVolume"};String[] volumeLabels={"Master volume","Music volume","Effects volume"};
        for(int i=0;i<volumeKeys.length;i++) {
            String key=volumeKeys[i];javafx.scene.control.Slider slider=new javafx.scene.control.Slider(0,1,sceneManager.getVolume(key));
            slider.setDisable(!sceneManager.supportsVolume());slider.setBlockIncrement(0.05);
            slider.valueChangingProperty().addListener((p,old,changing)->{if(!changing)sceneManager.setVolume(key,slider.getValue());});
            slider.setOnMouseReleased(e->sceneManager.setVolume(key,slider.getValue()));
            slider.setOnKeyReleased(e->sceneManager.setVolume(key,slider.getValue()));
            panel.getChildren().add(new HBox(18,new Label(volumeLabels[i]),slider));
        }
        if(!sceneManager.supportsVolume())panel.getChildren().add(new Label("Volume adjustment unavailable on the current audio device."));
        Button apply = new Button("APPLY SETTINGS");
        apply.getStyleClass().addAll("menu-button", "button-primary");
        apply.setOnAction(event -> {
            sceneManager.setFullscreen(controls[2].isSelected());
            sceneManager.playSoundEffect("click");
            apply.setText("SETTINGS APPLIED");
        });
        panel.getChildren().add(apply);
        javafx.scene.control.ScrollPane scroll=new javafx.scene.control.ScrollPane(panel);scroll.setFitToWidth(true);scroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");root.setCenter(scroll);
        BorderPane.setAlignment(panel, Pos.CENTER);
        root.setBottom(ScreenLayout.footer(sceneManager, "PREFERENCES / SAVED ON THIS COMPUTER"));
        return root;
    }
}
