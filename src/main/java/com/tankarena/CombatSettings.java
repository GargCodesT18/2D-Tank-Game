package com.tankarena;

import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** In-match options preserve the active world. Multiplayer continues on the service. */
final class CombatSettings {
    static void show(SceneManager scenes,Window owner) {
        Dialog<Void> dialog=new Dialog<>();dialog.setTitle("Tank Arena / field settings");dialog.initOwner(owner);
        dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        ComboBox<GraphicsQuality> quality=new ComboBox<>();quality.getItems().setAll(GraphicsQuality.values());quality.setValue(scenes.getGraphicsQuality());quality.setOnAction(e->scenes.setGraphicsQuality(quality.getValue()));
        CheckBox motion=new CheckBox("Reduced motion");motion.setSelected(scenes.isReducedMotion());motion.setOnAction(e->scenes.setReducedMotion(motion.isSelected()));
        CheckBox shake=new CheckBox("Camera shake");shake.setSelected(scenes.isCameraShake());shake.setOnAction(e->scenes.setCameraShake(shake.isSelected()));
        CheckBox audio=new CheckBox("Sound effects");audio.setSelected(scenes.areSoundEffectsEnabled());audio.setOnAction(e->scenes.setSoundEffectsEnabled(audio.isSelected()));
        CheckBox fullscreen=new CheckBox("Fullscreen");fullscreen.setSelected(scenes.isFullscreen());fullscreen.setOnAction(e->scenes.setFullscreen(fullscreen.isSelected()));
        VBox box=new VBox(14,new Label("LOCAL OPTIONS / MULTIPLAYER CONTINUES ON THE SERVICE"),new Label("Effects quality"),quality,motion,shake,audio,fullscreen);
        box.setStyle("-fx-padding: 24;");dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getStylesheets().add(CombatSettings.class.getResource("/style.css").toExternalForm());dialog.show();
    }
    private CombatSettings() { }
}
