package com.tankarena;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import java.util.HashSet;
import java.util.Set;

/** Client view for a server-owned duel. Clients only send controls and render snapshots. */
final class MultiplayerGameScreen {
    private final SceneManager scenes;
    private final int playerId;
    private final GameWorld world;
    private final Set<KeyCode> keys = new HashSet<>();
    private final Canvas canvas = new Canvas(1000,620);
    private final BattleCamera camera = new BattleCamera();
    private final Label[] scoreboard = new Label[GameRoom.MAX_PLAYERS];
    private final Label status = new Label("CONNECTED  /  SERVER AUTHORITATIVE");
    private final Label ownStats = new Label();
    private final Label matchTime = new Label("00:00");
    private final Label weaponCooldown = new Label();
    private final Label title = new Label("MATCH IN PROGRESS");
    private final GameplayHud combatHud=new GameplayHud();
    private int audioShots,audioDeaths;
    private double audioHealth=-1;
    private final Label details = new Label();
    private StackPane overlay;
    private StackPane shell;
    private MatchResultsView results;
    private int pendingWinner=-1;
    private double aimX = GameWorld.WIDTH / 2, aimY = GameWorld.HEIGHT / 2;
    private double scale = 1, offsetX, offsetY;
    private double mouseX = 500, mouseY = 310;
    private double pointerSceneX,pointerSceneY;
    private boolean pointerSeen;
    private long lastInput;
    private final FrameClock clock=new FrameClock();
    private boolean inFrame;
    private double frameSeconds;
    private boolean disposed;
    private boolean firing;
    private volatile boolean ended;
    private volatile int winner;

    MultiplayerGameScreen(SceneManager scenes, int playerId) {
        this.scenes = scenes; this.playerId = playerId;
        java.util.List<TankType> tanks = scenes.getNetworkTanks();
        if (tanks == null || tanks.isEmpty()) {
            tanks = java.util.List.of(scenes.getNetworkTankOne(), scenes.getNetworkTankTwo());
        }
        world = new GameWorld(tanks, scenes.getSelectedArena());
        world.enablePresentation();
        world.configureVisuals(scenes.getGraphicsQuality(),scenes.isReducedMotion(),scenes.isCameraShake());
    }

    Parent getView() {
        BorderPane root = ScreenLayout.create("MULTIPLAYER MATCH", "LIVE TCP SESSION  /  FREE FOR ALL");
        root.getStyleClass().add("gameplay-screen");
        root.setFocusTraversable(true);
        javafx.scene.layout.GridPane scores = new javafx.scene.layout.GridPane();scores.setHgap(8);scores.setVgap(6);
        for(int col=0;col<3;col++) { javafx.scene.layout.ColumnConstraints c=new javafx.scene.layout.ColumnConstraints();c.setPercentWidth(100.0/3);scores.getColumnConstraints().add(c); }
        for(int i=0;i<scoreboard.length;i++) {
            scoreboard[i]=new Label();scoreboard[i].setMaxWidth(Double.MAX_VALUE);scoreboard[i].getStyleClass().add("score-card");
            scoreboard[i].setStyle("-fx-text-fill: "+PlayerPalette.css(i)+";");scores.add(scoreboard[i],i%3,i/3);
        }
        VBox hud=new VBox(5,scores,combatHud);hud.setPadding(new Insets(0,18,4,18));root.setTop(new VBox(root.getTop(),hud));
        StackPane field = new StackPane(); field.getStyleClass().add("battlefield-frame");
        field.setPadding(new Insets(4)); field.setMinSize(0, 0); field.setPrefSize(0, 0);
        Runnable fitCanvas=()->{
            double fit=Math.max(0.05,Math.min((field.getWidth()-8)/1000,(field.getHeight()-8)/620));
            canvas.setScaleX(fit);canvas.setScaleY(fit);
        };
        field.widthProperty().addListener((p,o,n)->fitCanvas.run());field.heightProperty().addListener((p,o,n)->fitCanvas.run());
        canvas.setOnMouseMoved(this::recordPointer); canvas.setOnMouseDragged(this::recordPointer);
        canvas.setOnMousePressed(e -> { if (e.getButton() == MouseButton.PRIMARY && !ended) { firing = true; recordPointer(e); } });
        canvas.setOnMouseReleased(e -> { if (e.getButton() == MouseButton.PRIMARY) firing = false; });
        field.getChildren().add(canvas); overlay = createOverlay(); field.getChildren().add(overlay); root.setCenter(field);
        Button options=new Button("OPTIONS");options.getStyleClass().addAll("menu-button","button-secondary");
        options.setOnAction(e->{keys.clear();firing=false;CombatSettings.show(scenes,root.getScene().getWindow());});
        Button leave=new Button("LEAVE MATCH");leave.getStyleClass().addAll("menu-button","button-quiet");leave.setOnAction(e->scenes.showMainMenu());
        HBox footer=new HBox(12,status,new javafx.scene.layout.Region(),options,leave);footer.getStyleClass().add("combat-footer");HBox.setHgrow(footer.getChildren().get(1),Priority.ALWAYS);root.setBottom(footer);
        javafx.event.EventHandler<KeyEvent> keyDown = e -> { if (isMovement(e.getCode())) keys.add(e.getCode()); };
        javafx.event.EventHandler<KeyEvent> keyUp = e -> { if (isMovement(e.getCode())) keys.remove(e.getCode()); };
        AnimationTimer timer = new AnimationTimer() {
            @Override public void handle(long now) {
                if(inFrame)return;inFrame=true;
                try {
                frameSeconds=clock.tick(now);
                MultiplayerClient client = scenes.getMultiplayerClient();
                if(client!=null) { String snapshot=client.consumeSnapshot();if(snapshot!=null)world.applyNetworkSnapshot(snapshot); }
                if(!ended&&pendingWinner>=0&&world.isNetworkGameOver()&&world.getNetworkWinner()==pendingWinner){ended=true;showResult(false);}
                world.updateEffects(frameSeconds);
                world.updatePresentation(frameSeconds);
                world.configureVisuals(scenes.getGraphicsQuality(),scenes.isReducedMotion(),scenes.isCameraShake());
                world.updateVisuals(frameSeconds);
                playCombatAudio();
                if(root.getScene()!=null && root.getScene().getWindow()!=null && !root.getScene().getWindow().isFocused()) {keys.clear();firing=false;}
                if (client != null && !ended && now-lastInput>=33_333_333L) {
                    updateAim(mouseX,mouseY);
                    client.sendInput(keys.contains(KeyCode.W),
                            keys.contains(KeyCode.S), keys.contains(KeyCode.A), keys.contains(KeyCode.D), aimX, aimY, firing);
                    lastInput=now;
                }
                draw();
                } finally {inFrame=false;}
            }
        };
        root.sceneProperty().addListener((p, old, scene) -> {
            if (old != null) { old.removeEventFilter(KeyEvent.KEY_PRESSED, keyDown); old.removeEventFilter(KeyEvent.KEY_RELEASED, keyUp); timer.stop();keys.clear();firing=false;disposed=true;if(results!=null)results.close(); }
            if (scene != null) { scene.addEventFilter(KeyEvent.KEY_PRESSED, keyDown); scene.addEventFilter(KeyEvent.KEY_RELEASED, keyUp); timer.start(); }
        });
        scenes.getMultiplayerClient().setListener(this::onMessage);
        shell=new StackPane(root);return shell;
    }

    private void onMessage(String message) {
        if (message.startsWith("GAME_OVER|")) {
            Platform.runLater(() -> {
                if(disposed)return;
                String snapshot=scenes.getMultiplayerClient().consumeSnapshot();if(snapshot!=null)world.applyNetworkSnapshot(snapshot);
                try {int parsed=Integer.parseInt(message.substring(10).trim());if(parsed<0||parsed>GameRoom.MAX_PLAYERS)return;pendingWinner=parsed;}catch(NumberFormatException invalid){return;}
            });
        } else if ("OPPONENT_DISCONNECTED".equals(message) || "DISCONNECTED".equals(message)) {
            Platform.runLater(() -> {if(!disposed && !ended){ended=true;showResult(true);}});
        } else if (message.startsWith("PLAYER_DISCONNECTED|") || message.startsWith("PLAYER_LEFT|")) {
            String[] p = message.split("\\|");
            Platform.runLater(() -> {if(!disposed)status.setText("PLAYER " + (p.length > 1 ? p[1] : "") + " DISCONNECTED / MATCH CONTINUES");});
        }
    }

    private void showResult(boolean lostConnection) {
        keys.clear();firing=false;
        if(!lostConnection) {
            MatchResult report=MatchResult.multiplayer(world,playerId,scenes::getNetworkName);
            results=new MatchResultsView(scenes,report,()->{scenes.closeMultiplayer();scenes.showNetworkLobby();});
            overlay.setVisible(false);shell.getChildren().get(0).setDisable(true);shell.getChildren().add(results);status.setText("MATCH COMPLETE");return;
        }
        boolean won = (winner == playerId);
        title.setText(lostConnection ? "CONNECTION LOST" : winner==0?"DRAW":(won ? "VICTORY" : "DEFEATED"));
        details.setText(lostConnection ? "The connection to the authoritative server was closed." :
                (won ? "YOU ARE THE LAST TANK STANDING!\n" : "YOUR TANK WAS DESTROYED\n")
                        + "WINNER          " + (winner > 0 ? "PLAYER " + winner : "DRAW")
                        + "\nYOUR VEHICLE    " + ownType()
                        + "\nARENA           " + scenes.getSelectedArena().getName()
                        + "\n\nCOMBAT REPORT\nDAMAGE DEALT       " + number(ownDamageDealt())
                        + "\nKILLS              " + world.getKills(playerId-1)
                        + "\nDAMAGE RECEIVED    " + number(ownDamageReceived())
                        + "\nACCURACY           " + accuracy() + "%\nPOWER-UPS          " + ownPowerUps()
                        + "\nWALLS DESTROYED    " + world.getPlayerWallsDestroyed(playerId-1)
                        + "\nBATTLE TIME        " + formatTime(world.getNetworkElapsed()));
        Button primary = (Button) overlay.getProperties().get("primary");
        primary.setDisable(false); primary.setText(lostConnection ? "RETURN TO MENU" : "PLAY AGAIN");
        primary.setOnAction(e -> { scenes.closeMultiplayer(); if (lostConnection) scenes.showMainMenu(); else scenes.showNetworkLobby(); });
        Button menuBtn = (Button) overlay.getProperties().get("menu");
        if (menuBtn != null) {
            menuBtn.setOnAction(e -> { scenes.closeMultiplayer(); scenes.showMainMenu(); });
        }
        overlay.setVisible(true); status.setText(lostConnection ? "SESSION CLOSED" : "MATCH COMPLETE");
    }

    private StackPane createOverlay() {
        StackPane layer = new StackPane(); layer.getStyleClass().add("game-overlay");
        VBox card = new VBox(12); card.getStyleClass().add("game-overlay-card"); card.setAlignment(Pos.CENTER);
        title.getStyleClass().add("game-overlay-title"); details.getStyleClass().add("game-overlay-message");
        Button primary = new Button("WAITING FOR RESULT"); primary.getStyleClass().addAll("menu-button", "button-primary");
        primary.setDisable(true); layer.getProperties().put("primary", primary);
        Button menu = new Button("RETURN TO MENU"); menu.getStyleClass().addAll("menu-button", "button-secondary");
        layer.getProperties().put("menu", menu);
        HBox btnRow = new HBox(12, primary, menu); btnRow.setAlignment(Pos.CENTER);
        card.getChildren().addAll(title, details, btnRow); layer.getChildren().add(card); layer.setVisible(false); return layer;
    }

    private void draw() {
        combatHud.update(world,playerId,world.getNetworkElapsed(),"FREE FOR ALL / "+world.getAliveCount()+" ALIVE",scenes.isReducedMotion());
        Tank myTank = world.getTank(playerId - 1);
        double ownHealth = (myTank != null) ? myTank.getHealth() : 0;
        ownStats.setText("HP  " + (int) ownHealth + "   /   BOOSTS  "
                + (myTank != null ? world.getTankBoostText(playerId - 1) : "NONE"));

        for(int i=0;i<scoreboard.length;i++) {
            Tank tank=world.getTank(i);
            scoreboard[i].setText(!world.isSlotActive(i)?"P"+(i+1)+" / EMPTY":
                    (i==playerId-1?"YOU / ":"")+scenes.getNetworkName(i+1)+" / "+
                    (tank.isAlive()?(int)tank.getHealth()+" HP":"ELIMINATED")+" / K "+world.getKills(i));
        }
        matchTime.setText(formatTime(world.getNetworkElapsed()));
        double ownCooldown = world.getPlayerFireTimer(playerId - 1);
        weaponCooldown.setText(ownCooldown > 0.01
                ? String.format("WEAPON COOLDOWN  %.1fs", ownCooldown)
                : "WEAPON READY");
        double w = canvas.getWidth(), h = canvas.getHeight(); if (w <= 0 || h <= 0) return;
        GraphicsContext g = canvas.getGraphicsContext2D(); g.setTransform(1,0,0,1,0,0); g.setFill(Color.web("#101717")); g.fillRect(0,0,w,h);
        Tank followed=myTank;
        if(myTank!=null && !myTank.isAlive()) {
            followed=world.getTanks().stream().filter(Tank::isAlive).findFirst().orElse(myTank);
            if(!ended)status.setText("ELIMINATED / SPECTATING");
        }
        int followedSlot=followed==null?-1:world.getTanks().indexOf(followed);
        camera.update(w,h,world.getWidth(),world.getHeight(),followedSlot<0?world.getWidth()/2:world.getVisualX(followedSlot),followedSlot<0?world.getHeight()/2:world.getVisualY(followedSlot),frameSeconds);
        scale=camera.getScale();offsetX=camera.getOffsetX();offsetY=camera.getOffsetY();
        updateAim(mouseX,mouseY);
        g.save();
        g.translate(offsetX+world.getShakeX(),offsetY+world.getShakeY());g.scale(scale,scale);g.translate(-camera.getX(),-camera.getY());
        world.render(g,camera.getX(),camera.getY(),camera.getViewWidth(),camera.getViewHeight());
        for(int i=0;i<GameRoom.MAX_PLAYERS;i++) {
            Tank t=world.getTank(i);if(!world.isSlotActive(i) || t==null || !t.isAlive())continue;
            g.setFill(PlayerPalette.color(i));g.fillText(i==playerId-1?"YOU":"P"+(i+1),world.getVisualX(i)-14,world.getVisualY(i)-44);
            if(world.getSpawnProtection()>0){g.setStroke(PlayerPalette.color(i));g.strokeOval(world.getVisualX(i)-32,world.getVisualY(i)-32,64,64);}
        }
        g.restore();
        if (!ended) { g.setStroke(Color.web("#e8cd89")); g.strokeOval(camera.screenX(aimX)+world.getShakeX()-7,camera.screenY(aimY)+world.getShakeY()-7,14,14); }
        double mw=Math.min(190,w*0.24),mh=mw*world.getHeight()/world.getWidth();
        world.renderMinimap(g,w-mw-12,h-mh-12,mw,mh,playerId,camera);
    }
    private void recordPointer(javafx.scene.input.MouseEvent event) {
        pointerSceneX=event.getSceneX();pointerSceneY=event.getSceneY();pointerSeen=true;updateAim(event.getX(),event.getY());
    }
    private void updateAim(double x, double y) {
        if(pointerSeen){javafx.geometry.Point2D local=canvas.sceneToLocal(pointerSceneX,pointerSceneY);x=local.getX();y=local.getY();}
        mouseX=x;mouseY=y;aimX=clamp(camera.worldX(x-world.getShakeX()),0,world.getWidth());aimY=clamp(camera.worldY(y-world.getShakeY()),0,world.getHeight());
    }
    private void playCombatAudio() {
        int shots=0,deaths=0;for(int i=0;i<6;i++){shots+=world.getPlayerShotsFired(i);if(world.isSlotActive(i)&&!world.getTank(i).isAlive())deaths++;}
        if(shots>audioShots)scenes.playSoundEffect("fire");if(deaths>audioDeaths)scenes.playSoundEffect("explosion");
        Tank local=world.getTank(playerId-1);if(local!=null){if(audioHealth>=0&&local.getHealth()<audioHealth)scenes.playSoundEffect("impact");audioHealth=local.getHealth();}
        audioShots=shots;audioDeaths=deaths;
    }
    private TankType ownType() {
        java.util.List<TankType> tanks = scenes.getNetworkTanks();
        if (tanks != null && playerId >= 1 && playerId <= tanks.size()) return tanks.get(playerId - 1);
        return playerId == 1 ? scenes.getNetworkTankOne() : scenes.getNetworkTankTwo();
    }
    private double ownDamageDealt() { return world.getPlayerDamageDealt(playerId - 1); }
    private double ownDamageReceived() { return world.getPlayerDamageReceived(playerId - 1); }
    private int ownShotsFired() { return world.getPlayerShotsFired(playerId - 1); }
    private int ownShotsHit() { return world.getPlayerShotsHit(playerId - 1); }
    private int ownPowerUps() { return world.getPlayerPowerUpsCollected(playerId - 1); }
    private int accuracy() { return ownShotsFired() == 0 ? 0 : (int) Math.round(100.0 * ownShotsHit() / ownShotsFired()); }
    private static String number(double value) { return String.format("%.0f", value); }
    private static String formatTime(double seconds) { long n = (long) seconds; return String.format("%02d:%02d", n / 60, n % 60); }
    private static Label label(String value) { Label l = new Label(value); l.getStyleClass().add("hud-heading"); return l; }
    private static boolean isMovement(KeyCode c) { return c == KeyCode.W || c == KeyCode.A || c == KeyCode.S || c == KeyCode.D; }
    private static double clamp(double v, double min, double max) { return Math.max(min, Math.min(max, v)); }
}
