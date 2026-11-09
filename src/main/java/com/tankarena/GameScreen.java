package com.tankarena;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.Parent;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import java.util.*;

/** Single-player presentation. The session advances independently of keyboard and pointer events. */
public final class GameScreen {
    private enum State { PLAYING,PAUSED,RESOLVING,VICTORY,DEFEAT,DRAW }
    private final SceneManager scenes;
    private final GameWorld world;
    private final SinglePlayerSession session;
    private final BattleCamera camera=new BattleCamera();
    private final Set<KeyCode> heldKeys=new HashSet<>();
    private final Canvas canvas=new Canvas();
    private final GameplayHud hud=new GameplayHud();
    private final Label status=new Label("WASD MOVE  /  MOUSE AIM  /  HOLD CLICK TO FIRE");
    private final StackPane overlay=new StackPane();
    private final Label overlayTitle=new Label(),overlayText=new Label();
    private final Button primary=button("RESUME","button-primary"),restart=button("RESTART","button-secondary");
    private final Button options=button("SETTINGS","button-secondary");
    private State state=State.PLAYING;
    private boolean firing,pointerSeen,focusedOnce;
    private double pointerX,pointerY,aimX=500,aimY=310,previousHealth,resultDelay;
    private int shots,pickups,dead;
    private final FrameClock clock=new FrameClock();
    private boolean inFrame;
    private BorderPane root;
    private StackPane shell;
    private MatchResultsView results;
    public GameScreen(SceneManager scenes) {
        this.scenes=scenes;world=new GameWorld(scenes.getSelectedTankType(),scenes.getSelectedArena());
        world.configureSinglePlayer(scenes.getDifficulty(),scenes.getEnemyCount());
        world.configureVisuals(scenes.getGraphicsQuality(),scenes.isReducedMotion(),scenes.isCameraShake());
        session=new SinglePlayerSession(world);previousHealth=world.getPlayerHealth();
    }
    public Parent getView() {
        root=ScreenLayout.create("FIELD OPERATIONS","SKIRMISH / "+scenes.getDifficulty().name()+" / "+world.getBotCount()+" HOSTILES");
        root.getStyleClass().add("gameplay-screen");root.setTop(new VBox(root.getTop(),hud));root.setFocusTraversable(true);
        StackPane field=new StackPane();field.getStyleClass().add("battlefield-frame");field.setMinSize(0,0);field.setPrefSize(0,0);
        canvas.widthProperty().bind(field.widthProperty());canvas.heightProperty().bind(field.heightProperty());
        canvas.setOnMouseMoved(this::pointer);canvas.setOnMouseDragged(this::pointer);
        canvas.setOnMousePressed(e->{if(e.getButton()==MouseButton.PRIMARY&&state==State.PLAYING){pointer(e);firing=true;root.requestFocus();}});
        root.addEventFilter(MouseEvent.MOUSE_RELEASED,e->{if(e.getButton()==MouseButton.PRIMARY)firing=false;});
        buildOverlay();field.getChildren().addAll(canvas,overlay);root.setCenter(field);
        Button pause=button("PAUSE","button-secondary");pause.setOnAction(e->pause());
        Button menu=button("MAIN MENU","button-quiet");menu.setOnAction(e->scenes.showMainMenu());
        HBox footer=new HBox(14,status,new Region(),pause,menu);footer.getStyleClass().add("combat-footer");footer.setAlignment(Pos.CENTER_LEFT);HBox.setHgrow(footer.getChildren().get(1),Priority.ALWAYS);root.setBottom(footer);
        AnimationTimer loop=new AnimationTimer(){@Override public void handle(long now){
            if(inFrame)return;inFrame=true;
            try {
            double dt=clock.tick(now);
            boolean focused=root.getScene()!=null&&root.getScene().getWindow()!=null&&root.getScene().getWindow().isFocused();
            if(focused)focusedOnce=true;
            if(!focused){heldKeys.clear();firing=false;if(focusedOnce&&state==State.PLAYING)pause();}
            world.configureVisuals(scenes.getGraphicsQuality(),scenes.isReducedMotion(),scenes.isCameraShake());
            if(state==State.PLAYING) {
                updateAim();session.advance(dt,new GameWorld.PlayerInput(heldKeys.contains(KeyCode.W),heldKeys.contains(KeyCode.S),heldKeys.contains(KeyCode.A),heldKeys.contains(KeyCode.D),aimX,aimY,firing));
                world.updateVisuals(dt);audio();
                if(!world.isPlayerAlive()||world.getAliveEnemyCount()==0){state=State.RESOLVING;session.pause();resultDelay=.9;heldKeys.clear();firing=false;}
            } else if(state==State.RESOLVING) {
                world.updateEffects(dt);world.updateVisuals(dt);resultDelay-=dt;if(resultDelay<=0)result();
            }
            render(dt);hud.update(world,1,session.elapsed(),world.getArenaName()+" / "+world.getAliveEnemyCount()+" HOSTILES",scenes.isReducedMotion());
            } finally {inFrame=false;}
        }};
        javafx.event.EventHandler<KeyEvent> down=e->{
            if(e.getCode()==KeyCode.ESCAPE){if(state==State.PAUSED)resume();else pause();e.consume();}
            else if(movement(e.getCode())){if(state==State.PLAYING)heldKeys.add(e.getCode());e.consume();}
        };
        javafx.event.EventHandler<KeyEvent> up=e->{heldKeys.remove(e.getCode());};
        root.sceneProperty().addListener((p,old,scene)->{
            if(old!=null){old.removeEventFilter(KeyEvent.KEY_PRESSED,down);old.removeEventFilter(KeyEvent.KEY_RELEASED,up);loop.stop();heldKeys.clear();firing=false;if(results!=null)results.close();}
            if(scene!=null){scene.addEventFilter(KeyEvent.KEY_PRESSED,down);scene.addEventFilter(KeyEvent.KEY_RELEASED,up);clock.reset();loop.start();Platform.runLater(root::requestFocus);}
        });
        shell=new StackPane(root);return shell;
    }
    private void buildOverlay() {
        overlay.getStyleClass().add("game-overlay");overlayTitle.getStyleClass().add("game-overlay-title");overlayText.getStyleClass().add("game-overlay-message");overlayText.setWrapText(true);
        primary.setOnAction(e->{if(state==State.PAUSED)resume();else restart();});restart.setOnAction(e->restart());
        options.setOnAction(e->CombatSettings.show(scenes,root.getScene().getWindow()));
        Button menu=button("MAIN MENU","button-quiet");menu.setOnAction(e->scenes.showMainMenu());
        VBox card=new VBox(13,overlayTitle,overlayText,primary,restart,options,menu);card.setAlignment(Pos.CENTER);card.setMaxWidth(490);card.getStyleClass().add("game-overlay-card");
        for(Button b:new Button[]{primary,restart,options,menu})b.setMaxWidth(Double.MAX_VALUE);
        overlay.getChildren().add(card);overlay.setVisible(false);
    }
    private void pointer(MouseEvent e){pointerX=e.getSceneX();pointerY=e.getSceneY();pointerSeen=true;updateAim();}
    private void updateAim() {
        if(!pointerSeen)return;
        Point2D local=canvas.sceneToLocal(pointerX,pointerY);
        aimX=clamp(camera.worldX(local.getX()-world.getShakeX()),0,world.getWidth());
        aimY=clamp(camera.worldY(local.getY()-world.getShakeY()),0,world.getHeight());
    }
    private void render(double dt) {
        double w=canvas.getWidth(),h=canvas.getHeight();if(w<=0||h<=0)return;
        GraphicsContext g=canvas.getGraphicsContext2D();g.setTransform(1,0,0,1,0,0);g.setFill(Color.web("#0e181b"));g.fillRect(0,0,w,h);
        camera.update(w,h,world.getWidth(),world.getHeight(),world.getPlayerX(),world.getPlayerY(),state==State.PAUSED?0:dt);
        updateAim();double scale=camera.getScale(),ox=camera.getOffsetX(),oy=camera.getOffsetY();
        g.save();
        g.translate(ox+world.getShakeX(),oy+world.getShakeY());g.scale(scale,scale);g.translate(-camera.getX(),-camera.getY());
        world.render(g,camera.getX(),camera.getY(),camera.getViewWidth(),camera.getViewHeight());g.restore();
        // Canvas clips its own bounds. Opaque letterbox strips avoid per-frame path-mask uploads.
        g.setFill(Color.web("#0e181b"));
        if(ox>0){g.fillRect(0,0,ox,h);g.fillRect(w-ox,0,ox,h);}
        if(oy>0){g.fillRect(0,0,w,oy);g.fillRect(0,h-oy,w,oy);}
        if(state==State.PLAYING) {
            double x=camera.screenX(aimX)+world.getShakeX(),y=camera.screenY(aimY)+world.getShakeY();
            g.setStroke(Color.web("#fff2bb"));g.setLineWidth(1.4);g.strokeOval(x-8,y-8,16,16);
            g.strokeLine(x-15,y,x-10,y);g.strokeLine(x+10,y,x+15,y);g.strokeLine(x,y-15,x,y-10);g.strokeLine(x,y+10,x,y+15);
        }
        double mw=Math.min(175,w*.22),mh=mw*world.getHeight()/world.getWidth();world.renderMinimap(g,w-mw-18,h-mh-18,mw,mh,1,camera);
    }
    private void pause(){if(state!=State.PLAYING)return;state=State.PAUSED;session.pause();heldKeys.clear();firing=false;overlayTitle.setText("PAUSED");overlayText.setText("Simulation stopped. Your skirmish will resume here.");primary.setText("RESUME");overlay.setVisible(true);}
    private void resume(){if(state!=State.PAUSED)return;state=State.PLAYING;session.resume();clock.reset();overlay.setVisible(false);root.requestFocus();}
    private void restart(){if(results!=null){results.close();shell.getChildren().remove(results);results=null;}root.setDisable(false);session.reset();state=State.PLAYING;shots=pickups=dead=0;previousHealth=world.getPlayerHealth();heldKeys.clear();firing=false;clock.reset();overlay.setVisible(false);root.requestFocus();}
    private void result() {
        MatchResult report=MatchResult.solo(world,scenes.getDifficulty(),session.elapsed());
        state=switch(report.outcome()){case VICTORY->State.VICTORY;case DEFEAT->State.DEFEAT;case DRAW->State.DRAW;};
        overlay.setVisible(false);root.setDisable(true);results=new MatchResultsView(scenes,report,this::restart);shell.getChildren().add(results);
    }
    private void audio() {
        int currentShots=world.getPlayerShotsFired()+world.getEnemyShotsFired(),currentDead=world.getBotCount()-world.getAliveEnemyCount()+(world.isPlayerAlive()?0:1);
        if(currentShots>shots)scenes.playSoundEffect("fire");if(world.getPlayerHealth()<previousHealth)scenes.playSoundEffect("impact");
        if(world.getPowerUpsCollected()>pickups)scenes.playSoundEffect("click");if(currentDead>dead)scenes.playSoundEffect("explosion");
        shots=currentShots;dead=currentDead;pickups=world.getPowerUpsCollected();previousHealth=world.getPlayerHealth();
    }
    GameWorld worldForVerification(){return world;} SinglePlayerSession sessionForVerification(){return session;}
    private static boolean movement(KeyCode key){return key==KeyCode.W||key==KeyCode.A||key==KeyCode.S||key==KeyCode.D;}
    private static Button button(String text,String style){Button b=new Button(text);b.getStyleClass().addAll("menu-button",style);return b;}
    private static double clamp(double n,double low,double high){return Math.max(low,Math.min(high,n));}
}
