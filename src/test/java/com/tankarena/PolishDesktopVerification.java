package com.tankarena;

import javafx.animation.*;
import javafx.application.*;
import javafx.scene.*;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;

/** Real JavaFX verification of autonomous solo play, pause, options, responsive HUDs and menus. */
public final class PolishDesktopVerification extends Application {
    private Stage stage;private SceneManager scenes;private GameScreen screen;private long deadline,phaseStart,previous;private int phase,frames,mapIndex,size,qualityIndex;
    private double enemyX,enemyY,humanX,humanY,elapsed;private String pausedState;private Throwable failure;
    private boolean stepping;
    private final List<Long> intervals=new ArrayList<>();
    private final Path output=Path.of(System.getProperty("tankarena.verification.output","verification/gameplay"));
    private long peakHeap;
    private final int[][] sizes={{900,600},{1280,800},{1920,1080}};
    public static void main(String[] args){launch(args);}
    @Override public void start(Stage stage)throws Exception {
        this.stage=stage;Files.createDirectories(output);scenes=new SceneManager(stage);scenes.setEnemyCount(1);scenes.setDifficulty(DifficultyProfile.NORMAL);scenes.setSelectedArena(ArenaMap.CROSSFIRE);
        stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.ANY,event->{
            if(event.getCode()==javafx.scene.input.KeyCode.W||event.getCode()==javafx.scene.input.KeyCode.A||event.getCode()==javafx.scene.input.KeyCode.S||event.getCode()==javafx.scene.input.KeyCode.D)event.consume();
        });
        stage.setTitle("Tank Arena / polish verification");stage.setWidth(1280);stage.setHeight(800);stage.show();stage.toFront();stage.requestFocus();solo();
        deadline=System.nanoTime()+120_000_000_000L;phaseStart=System.nanoTime();
        new AnimationTimer(){@Override public void handle(long now){
            if(stepping)return;stepping=true;
            try {
            try{if(now>deadline)throw new AssertionError("Polish desktop timeout at phase "+phase);step(now);}
            catch(Throwable ex){failure=ex;System.err.println("Polish desktop check failed: "+ex.getClass().getSimpleName()+" phase "+phase);stop();cleanup();Platform.exit();}
            if(phase==20){stop();cleanup();Platform.exit();}
            } finally {stepping=false;}
        }}.start();
    }
    private void solo(){screen=new GameScreen(scenes);stage.getScene().setRoot(screen.getView());stage.requestFocus();frames=0;}
    private Parent root(){return stage.getScene().getRoot();}
    private void step(long now)throws Exception {
        if(phase==0) {
            if(++frames<40)return;enemyX=screen.worldForVerification().getEnemyX();enemyY=screen.worldForVerification().getEnemyY();humanX=screen.worldForVerification().getPlayerX();humanY=screen.worldForVerification().getPlayerY();phaseStart=now;phase=1;
        }else if(phase==1) {
            if(now-phaseStart<2_000_000_000L)return;
            check(screen.sessionForVerification().elapsed()>1,"Actual AnimationTimer failed to advance without input");
            check(Math.hypot(screen.worldForVerification().getEnemyX()-enemyX,screen.worldForVerification().getEnemyY()-enemyY)>15,"Enemy did not move while keyboard idle");
            check(screen.worldForVerification().getPlayerX()==humanX&&screen.worldForVerification().getPlayerY()==humanY,"Human position changed during isolated idle interval");save("stationary-player-ai");
            check(screen.worldForVerification().isPlayerAlive(),"Pause scenario must still be a live match");button("PAUSE").fire();elapsed=screen.sessionForVerification().elapsed();pausedState=screen.worldForVerification().networkSnapshot(0,false);phaseStart=now;phase=2;
        }else if(phase==2) {
            if(now-phaseStart<500_000_000L)return;check(screen.sessionForVerification().paused(),"Pause state missing");check(elapsed==screen.sessionForVerification().elapsed(),"Pause advanced clock");check(pausedState.equals(screen.worldForVerification().networkSnapshot(0,false)),"Pause advanced simulation");save("pause-menu");
            button("RESUME").fire();phase=3;frames=0;
        }else if(phase==3) {
            if(++frames<20)return;check(screen.sessionForVerification().elapsed()>elapsed,"Resume did not advance clock");button("PAUSE").fire();
            javafx.application.Platform.runLater(()->{
                for(javafx.stage.Window window:javafx.stage.Window.getWindows().toArray(javafx.stage.Window[]::new)) {
                    if(window==stage||window.getScene()==null||!(window.getScene().getRoot() instanceof DialogPane pane))continue;
                    for(Node node:pane.lookupAll(".combo-box"))if(node instanceof ComboBox<?> combo)combo.getSelectionModel().select(GraphicsQuality.MEDIUM.ordinal());
                    ((Button)pane.lookupButton(ButtonType.CLOSE)).fire();
                }
            });
            phase=4;button("SETTINGS").fire();
        }else if(phase==4) {
            check(scenes.getGraphicsQuality()==GraphicsQuality.MEDIUM,"In-match settings were not applied");button("RESTART").fire();check(screen.sessionForVerification().elapsed()<.2,"Restart failed");
            phase=5;mapIndex=0;size=Boolean.getBoolean("tankarena.verification.profile")?2:0;configureMap();
        }else if(phase==5) {
            frames++;if(frames>30&&previous!=0)intervals.add(now-previous);previous=now;
            // Keep the workload active and particle-heavy for the renderer benchmark.
            GameWorld world=screen.worldForVerification();
            for(Tank tank:world.getTanks())if(tank.isAlive()&&tank.getHealth()<(Boolean.getBoolean("tankarena.verification.regeneration")?tank.getMaxHealth()*.2:tank.getMaxHealth()))tank.applyPowerUp(PowerUpType.REPAIR);
            peakHeap=Math.max(peakHeap,Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory());
            if(frames%12==0)world.getVisuals().burst(world.getPlayerX()+60,world.getPlayerY(),120,javafx.scene.paint.Color.ORANGE,1);
            if(frames<150)return;
            root().applyCss();root().layout();check(root().lookupAll(".combat-hud").size()==1,"Shared HUD missing in "+root().getClass().getSimpleName());check(TankArtwork.cacheSize()<=32,"Artwork cache exceeded bound");
            save("solo-"+scenes.getSelectedArena().name().toLowerCase()+"-"+scenes.getGraphicsQuality().name().toLowerCase()+"-"+sizes[size][0]+"x"+sizes[size][1]);
            long total=intervals.stream().mapToLong(Long::longValue).sum();Collections.sort(intervals);
            int[] requested=sizes[size];check(stage.getScene().getWidth()>=requested[0]-30&&stage.getScene().getHeight()>=requested[1]-65,"Operating system constrained the renderer viewport");
            String line=String.format(Locale.ROOT,"%s / %s / 5 bots / %dx%d / particle-heavy: %.1f pulses/s; p95 %.2f ms; p99 %.2f ms; heap observed <= %.1f MiB%n",scenes.getSelectedArena(),scenes.getGraphicsQuality(),sizes[size][0],sizes[size][1],intervals.size()*1e9/total,intervals.get((int)(intervals.size()*.95))/1e6,intervals.get((int)(intervals.size()*.99))/1e6,peakHeap/1048576.0);
            Files.writeString(output.resolve("desktop-benchmark.txt"),line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);System.out.print(line);
            if(Boolean.getBoolean("tankarena.verification.profile")){phase=20;return;}
            if(++size<3){configureMap();return;}size=0;if(++mapIndex<3){configureMap();return;}
            if(qualityIndex==0){qualityIndex=1;mapIndex=0;configureMap();return;}
            phase=6;frames=0;Platform.runLater(()->scenes.setFullscreen(true));
        }else if(phase==6) {
            if(++frames<30)return;check(stage.isFullScreen(),"Fullscreen did not activate");save("fullscreen");scenes.setFullscreen(false);phase=7;frames=0;
        }else if(phase==7) {
            if(++frames<20)return;stage.setWidth(900);stage.setHeight(600);scenes.showMainMenu();phase=8;frames=0;
        }else if(phase==8) {
            if(++frames<40)return;check(button("EXIT GAME").localToScene(button("EXIT GAME").getBoundsInLocal()).getMaxY()<stage.getScene().getHeight()-35,"Compact menu hides its exit action");save("main-menu");button("▶   PLAY").fire();phase=9;frames=0;
        }else if(phase==9) {
            if(++frames<40)return;save("mode-selection");button("SINGLE PLAYER").fire();phase=10;frames=0;
        }else if(phase==10) {
            if(++frames<40)return;check(button("DEPLOY TO BATTLE").localToScene(button("DEPLOY TO BATTLE").getBoundsInLocal()).getMaxY()<stage.getScene().getHeight(),"Garage deployment action is outside the viewport");save("garage-900x600");button("DEPLOY TO BATTLE").fire();phase=13;frames=0;
        }else if(phase==11) {
            if(++frames<40)return;save("settings-900x600");scenes.showHowToPlay();phase=12;frames=0;
        }else if(phase==12) {
            if(++frames<40)return;save("field-manual-900x600");
            System.out.println("Polished solo: idle AI, pause/resume/restart/settings, 5 bots, three large maps, 18 quality/resize workloads, fullscreen and all solo menus verified.");phase=20;
        }else if(phase==13) {
            if(++frames<40)return;check(root().lookupAll(".combat-hud").size()==1,"Garage deployment did not open a real game");save("garage-deployed-match");scenes.showSettings();phase=11;frames=0;
        }
    }
    private void configureMap(){
        ArenaMap[] maps={ArenaMap.INDUSTRIAL_WARZONE,ArenaMap.DESERT_OUTPOST,ArenaMap.URBAN_RUINS};
        scenes.setSelectedArena(maps[mapIndex]);scenes.setEnemyCount(5);scenes.setDifficulty(Boolean.getBoolean("tankarena.verification.regeneration")?DifficultyProfile.HARD:DifficultyProfile.NORMAL);scenes.setGraphicsQuality(qualityIndex==0?GraphicsQuality.HIGH:GraphicsQuality.MEDIUM);scenes.setReducedMotion(false);stage.setX(0);stage.setY(0);stage.setWidth(sizes[size][0]);stage.setHeight(sizes[size][1]);solo();previous=0;intervals.clear();peakHeap=0;
        if(Boolean.getBoolean("tankarena.verification.regeneration"))for(Tank tank:screen.worldForVerification().getTanks()){tank.takeDamage(tank.getMaxHealth()*.55);tank.updateRegeneration(5.9,RegenerationRules.DEFAULT);}
    }
    private Button button(String text){root().applyCss();root().layout();return root().lookupAll(".button").stream().filter(n->n instanceof Button b&&b.getText().equals(text)&&b.isVisible()).map(n->(Button)n).findFirst().orElseThrow(()->new AssertionError("Missing button: "+text));}
    private void save(String name)throws Exception {
        root().applyCss();root().layout();WritableImage image=root().snapshot(null,null);BufferedImage bitmap=new BufferedImage((int)image.getWidth(),(int)image.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++)bitmap.setRGB(x,y,image.getPixelReader().getArgb(x,y));ImageIO.write(bitmap,"png",output.resolve(name+".png").toFile());
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private void cleanup(){scenes.setFullscreen(false);scenes.closeMultiplayer();scenes.closeAudio();stage.close();}
    @Override public void stop(){if(failure!=null)throw new RuntimeException("Polish verification failed",failure);}
}
