package com.tankarena;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** Combined tank garage and match setup: selected values persist until the next match. */
public final class GarageScreen {
    private static final Color[] TANK_COLORS = {
            Color.web("#b99650"), Color.web("#5f9a8d"), Color.web("#8c895f"), Color.web("#77799b")
    };
    private final SceneManager sceneManager;
    private final Canvas tankPreview = new Canvas(190, 135);
    private final Label selectedName = new Label();
    private final Label roleText = new Label();
    private final Label[] statValues = new Label[4];
    private final Button[] tankButtons = new Button[TankType.values().length];
    private final Button[] arenaButtons = new Button[ArenaMap.values().length];

    public GarageScreen(SceneManager sceneManager) { this.sceneManager = sceneManager; }

    public Parent getView() {
        BorderPane root = ScreenLayout.create("MATCH SETUP", "VEHICLE BAY  /  CONFIGURE YOUR DEPLOYMENT");
        javafx.scene.layout.FlowPane content = new javafx.scene.layout.FlowPane(18,18);content.setPrefWrapLength(1100);content.setRowValignment(javafx.geometry.VPos.TOP);
        content.setPadding(new Insets(18, 38, 22, 38));

        VBox preview = new VBox(10);
        preview.getStyleClass().add("panel");
        preview.setAlignment(Pos.CENTER);
        preview.setPadding(new Insets(18));
        preview.setMinWidth(270);
        Label previewTitle = new Label("SELECTED PLATFORM");
        previewTitle.getStyleClass().add("eyebrow");
        selectedName.getStyleClass().add("section-title");
        roleText.getStyleClass().add("muted-text");
        preview.getChildren().addAll(previewTitle, tankPreview, selectedName, roleText);

        VBox tankPicker = new VBox(10);
        tankPicker.setMinWidth(350);
        Label tankHeading = new Label("CHOOSE YOUR TANK");
        tankHeading.getStyleClass().add("eyebrow");
        GridPane tankGrid = new GridPane();
        tankGrid.setHgap(8);
        tankGrid.setVgap(8);
        for (TankType type : TankType.values()) {
            Button button = new Button(type.name() + "\n" + type.getRole());
            button.getStyleClass().addAll("menu-button", "roster-card");
            button.setWrapText(true);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setMinHeight(66);
            button.setOnAction(event -> {
                sceneManager.setSelectedTankType(type);
                updateTankSelection();
                sceneManager.playSoundEffect("click");
            });
            tankButtons[type.ordinal()] = button;
            tankGrid.add(button, type.ordinal() % 2, type.ordinal() / 2);
            GridPane.setHgrow(button, Priority.ALWAYS);
        }
        Label statsHeading = new Label("COMBAT SPECIFICATIONS");
        statsHeading.getStyleClass().add("eyebrow");
        GridPane stats = new GridPane();
        stats.setHgap(14);
        stats.setVgap(8);
        String[] labels = {"HEALTH", "SPEED", "DAMAGE", "FIRE RATE"};
        for (int i = 0; i < labels.length; i++) {
            Label label = new Label(labels[i]);
            label.getStyleClass().add("stat-name");
            Label value = new Label();
            value.getStyleClass().add("stat-value");
            statValues[i] = value;
            stats.add(label, 0, i);
            stats.add(value, 1, i);
        }
        tankPicker.getChildren().addAll(tankHeading, tankGrid, statsHeading, stats);

        VBox arenaPicker = new VBox(10);
        arenaPicker.setMinWidth(330);
        Label arenaHeading = new Label("CHOOSE ARENA");
        arenaHeading.getStyleClass().add("eyebrow");
        for (ArenaMap arena : ArenaMap.values()) {
            Button button = new Button(arena.getName() + "\n" + arena.getDescription());
            Canvas mapPreview = new Canvas(82, 50);
            arena.renderPreview(mapPreview.getGraphicsContext2D(), mapPreview.getWidth(), mapPreview.getHeight());
            button.setGraphic(mapPreview);
            button.getStyleClass().addAll("menu-button", "roster-card");
            button.setWrapText(true);
            button.setMinHeight(70);
            button.setMaxWidth(Double.MAX_VALUE);
            button.setOnAction(event -> {
                sceneManager.setSelectedArena(arena);
                updateArenaSelection();
                sceneManager.playSoundEffect("click");
            });
            arenaButtons[arena.ordinal()] = button;
            arenaPicker.getChildren().add(button);
        }
        Button deploy = new Button("DEPLOY TO BATTLE");
        javafx.scene.control.ComboBox<DifficultyProfile> difficulty=new javafx.scene.control.ComboBox<>();difficulty.getItems().setAll(DifficultyProfile.values());difficulty.setValue(sceneManager.getDifficulty());
        difficulty.setOnAction(e->sceneManager.setDifficulty(difficulty.getValue()));
        javafx.scene.control.Spinner<Integer> enemies=new javafx.scene.control.Spinner<>(1,5,sceneManager.getEnemyCount());enemies.setPrefWidth(85);
        enemies.valueProperty().addListener((p,o,n)->sceneManager.setEnemyCount(n));
        tankPicker.getChildren().addAll(new Label("BOT DIFFICULTY"),difficulty,new HBox(12,new Label("HOSTILE TANKS"),enemies));
        deploy.getStyleClass().addAll("menu-button", "button-primary");
        deploy.setMaxWidth(Double.MAX_VALUE);
        deploy.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showGame();
        });
        Label selection = new Label("Your choices affect tank stats, cover, and firing lanes.");
        selection.getStyleClass().add("muted-text");
        arenaPicker.getChildren().add(selection);

        HBox.setHgrow(tankPicker, Priority.ALWAYS);
        HBox.setHgrow(arenaPicker, Priority.ALWAYS);
        content.getChildren().addAll(preview, tankPicker, arenaPicker);
        for(VBox pane:new VBox[]{preview,tankPicker,arenaPicker}){pane.setMinWidth(0);pane.setPrefWidth(320);pane.setMaxWidth(340);}
        preview.setMaxHeight(260);preview.setAlignment(Pos.TOP_CENTER);tankPicker.setMaxHeight(javafx.scene.layout.Region.USE_PREF_SIZE);arenaPicker.setMaxHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        javafx.scene.control.ScrollPane scroll=new javafx.scene.control.ScrollPane(content);scroll.setFitToWidth(true);scroll.setStyle("-fx-background: transparent; -fx-background-color: transparent;");root.setCenter(scroll);
        Button back=ScreenLayout.backButton(() -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showGameModes();
        }, "←   BACK TO MODES");
        HBox actions=new HBox(14,back,new javafx.scene.layout.Region(),deploy);actions.setPadding(new Insets(10,38,12,38));HBox.setHgrow(actions.getChildren().get(1),Priority.ALWAYS);root.setBottom(actions);
        updateTankSelection();
        updateArenaSelection();
        return root;
    }

    private void updateTankSelection() {
        TankType type = sceneManager.getSelectedTankType();
        selectedName.setText(type.name());
        roleText.setText(type.getRole());
        statValues[0].setText(String.format("%.0f HP", type.getHealth()));
        statValues[1].setText(String.format("%.0f UNITS / SEC", type.getSpeed()));
        statValues[2].setText(String.format("%.0f DAMAGE", type.getDamage()));
        statValues[3].setText(String.format("%.2f SHOTS / SEC", type.getFireRate()));
        drawTank(type);
        for (TankType candidate : TankType.values()) {
            Button button = tankButtons[candidate.ordinal()];
            if (button == null) continue;
            button.setText(candidate.name() + (candidate == type ? "  /  SELECTED\n" : "\n") + candidate.getRole());
            updateSelectionStyle(button, candidate == type);
        }
    }

    private void updateArenaSelection() {
        ArenaMap selected = sceneManager.getSelectedArena();
        for (ArenaMap arena : ArenaMap.values()) {
            Button button = arenaButtons[arena.ordinal()];
            if (button == null) continue;
            button.setText(arena.getName() + (arena == selected ? "  /  SELECTED\n" : "\n")
                    + arena.getDescription());
            updateSelectionStyle(button, arena == selected);
        }
    }

    private static void updateSelectionStyle(Button button, boolean selected) {
        button.getStyleClass().remove("button-primary");
        button.getStyleClass().remove("button-secondary");
        button.getStyleClass().add(selected ? "button-primary" : "button-secondary");
    }

    private void drawTank(TankType type) {
        GraphicsContext graphics=tankPreview.getGraphicsContext2D();
        graphics.clearRect(0,0,tankPreview.getWidth(),tankPreview.getHeight());
        TankArtwork.preview(graphics,type,TANK_COLORS[type.ordinal()],95,72,2.3);
    }
}
