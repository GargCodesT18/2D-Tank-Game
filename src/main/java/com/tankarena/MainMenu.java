package com.tankarena;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** Main launcher screen and entry point to the other Phase 1 screens. */
public final class MainMenu {
    private final SceneManager sceneManager;

    public MainMenu(SceneManager sceneManager) {
        this.sceneManager = sceneManager;
    }

    public Parent getView() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("screen");
        root.getStyleClass().add("main-menu");

        HBox topBar = new HBox(new Label("TA  /  TACTICAL SYSTEMS"), new Region(), new Label("TRAINING DIVISION  /  01"));
        topBar.getStyleClass().add("top-bar");
        HBox.setHgrow(topBar.getChildren().get(1), javafx.scene.layout.Priority.ALWAYS);
        root.setTop(topBar);

        VBox menu = new VBox(14);
        root.heightProperty().addListener((p,o,n)->{
            boolean compact=n.doubleValue()<660;menu.setSpacing(compact?8:14);
            if(compact&&!root.getStyleClass().contains("compact-menu"))root.getStyleClass().add("compact-menu");
            else if(!compact)root.getStyleClass().remove("compact-menu");
        });
        menu.setAlignment(Pos.CENTER_LEFT);
        menu.setMaxWidth(430);
        Label eyebrow = new Label("COMBAT SIMULATION  /  01");
        eyebrow.getStyleClass().add("eyebrow");
        Label title = new Label("TANK\nARENA");
        title.getStyleClass().add("hero-title");
        Label subtitle = new Label("FIELD OPERATIONS START HERE");
        subtitle.getStyleClass().add("subtitle");

        Button play = button("▶   PLAY", "button-hero");
        play.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showGameModes();
        });
        Button garage = button("TANK GARAGE", "button-secondary");
        garage.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showGarage();
        });
        Button howToPlay = button("HOW TO PLAY", "button-secondary");
        howToPlay.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showHowToPlay();
        });
        Button settings = button("SETTINGS", "button-secondary");
        settings.setOnAction(event -> {
            sceneManager.playSoundEffect("click");
            sceneManager.showSettings();
        });
        Button exit = button("EXIT GAME", "button-quiet");
        exit.setOnAction(event -> sceneManager.exit());

        menu.getChildren().addAll(eyebrow, title, subtitle, spacer(18), play, garage, howToPlay, settings, exit);
        StackPane centerpiece = new StackPane();
        Canvas backdrop = new Canvas();
        backdrop.widthProperty().bind(centerpiece.widthProperty());
        backdrop.heightProperty().bind(centerpiece.heightProperty());
        backdrop.widthProperty().addListener((observable, oldWidth, newWidth) -> drawBackdrop(backdrop));
        backdrop.heightProperty().addListener((observable, oldHeight, newHeight) -> drawBackdrop(backdrop));
        javafx.scene.control.ScrollPane menuScroll=new javafx.scene.control.ScrollPane(menu);menuScroll.setFitToWidth(true);menuScroll.setMaxWidth(420);menuScroll.getStyleClass().add("menu-scroll");
        centerpiece.getChildren().addAll(backdrop, menuScroll);
        StackPane.setAlignment(menuScroll, Pos.CENTER_LEFT);
        StackPane.setMargin(menuScroll, new Insets(14, 0, 14, 46));
        root.setCenter(centerpiece);

        HBox footer = new HBox(new Label("SECTOR 07  /  TACTICAL READY"), new Region(), new Label("TANK ARENA  /  "+System.getProperty("jpackage.app-version","1.3.0")));
        footer.getStyleClass().add("footer-bar");
        HBox.setHgrow(footer.getChildren().get(1), javafx.scene.layout.Priority.ALWAYS);
        root.setBottom(footer);
        return root;
    }

    private static void drawBackdrop(Canvas canvas) {
        double width=canvas.getWidth(),height=canvas.getHeight();if(width<=0||height<=0)return;
        GraphicsContext g=canvas.getGraphicsContext2D();g.clearRect(0,0,width,height);
        g.save();g.beginPath();g.rect(width*.44,0,width*.56,height);g.clip();
        g.translate(width*.50,height*.1);double scale=Math.max(.6,Math.min(width/1050,height/550));g.scale(scale,scale);
        BattlefieldArtwork.ground(g,ArenaMap.TRAINING_GROUNDS,0,0,800,650);
        Wall wall=new Wall(245,85,170,38);wall.render(g,ArenaMap.TRAINING_GROUNDS);
        new Wall(90,340,115,50,true).render(g,ArenaMap.TRAINING_GROUNDS);
        TankArtwork.preview(g,TankType.ASSAULT,Color.web("#a7b779"),240,260,3.0);
        TankArtwork.preview(g,TankType.SCOUT,Color.web("#6da794"),470,430,1.7);
        g.restore();g.setFill(new javafx.scene.paint.LinearGradient(0,0,width*.80,0,false,javafx.scene.paint.CycleMethod.NO_CYCLE,
                new javafx.scene.paint.Stop(0,Color.web("#102126")),new javafx.scene.paint.Stop(.5,Color.rgb(16,33,38,.98)),new javafx.scene.paint.Stop(1,Color.TRANSPARENT)));
        g.fillRect(0,0,width,height);
    }
    private static Button button(String text, String style) {
        Button button = new Button(text);
        button.getStyleClass().addAll("menu-button", style);
        button.setMaxWidth(Double.MAX_VALUE);
        return button;
    }

    private static Region spacer(double height) {
        Region region = new Region();
        region.setMinHeight(height);
        return region;
    }
}
