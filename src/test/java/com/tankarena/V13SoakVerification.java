package com.tankarena;

import javafx.animation.AnimationTimer;
import javafx.application.*;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import java.nio.file.*;
import java.util.*;

/** Real-time rendering soak; captures pulses and observed heap independently of accelerated CPU probes. */
public final class V13SoakVerification extends Application {
    private Stage stage;private SceneManager scenes;private GameScreen screen;private long began,previous,peakHeap,lastBurst;
    private int mapIndex,resets,maxParticles;private long healingFrames;private boolean stepping;private Throwable failure;
    private final List<Long> intervals=new ArrayList<>();
    private final int duration=Integer.getInteger("tankarena.verification.soak.seconds",300);
    private final ArenaMap[] maps={ArenaMap.INDUSTRIAL_WARZONE,ArenaMap.DESERT_OUTPOST,ArenaMap.URBAN_RUINS};
    private final int[][] sizes={{1280,800},{1920,1080},{900,600}};
    private final Path output=Path.of("verification/v1.3/soak.txt");
    public static void main(String[] args){launch(args);}
    @Override public void start(Stage stage)throws Exception {
        if(duration<30||duration>3600)throw new IllegalArgumentException("Soak duration must be 30..3600 seconds");
        this.stage=stage;scenes=new SceneManager(stage);scenes.setFullscreen(false);scenes.setReducedMotion(false);scenes.setEnemyCount(5);scenes.setDifficulty(DifficultyProfile.HARD);scenes.setGraphicsQuality(GraphicsQuality.HIGH);
        stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.ANY,event->event.consume());stage.setTitle("Tank Arena / real-time v1.3 soak");stage.show();configure();
        new AnimationTimer(){@Override public void handle(long now){
            if(stepping)return;stepping=true;
            try {
                GameWorld world=screen.worldForVerification();
                if(screen.sessionForVerification().paused())throw new AssertionError("Desktop focus loss paused the soak");
                if(previous>0)intervals.add(now-previous);previous=now;
                if(!world.isPlayerAlive()||world.getAliveEnemyCount()<5){screen=new GameScreen(scenes);stage.getScene().setRoot(screen.getView());stage.requestFocus();seed();world=screen.worldForVerification();resets++;}
                for(Tank tank:world.getTanks()){if(tank.isAlive()&&tank.getHealth()<tank.getMaxHealth()*.3)tank.applyPowerUp(PowerUpType.REPAIR);if(tank.isRegenerating())healingFrames++;}
                if(now-lastBurst>500_000_000L){world.getVisuals().burst(world.getPlayerX()+50,world.getPlayerY(),150,Color.ORANGE,1);lastBurst=now;}
                peakHeap=Math.max(peakHeap,Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory());maxParticles=Math.max(maxParticles,world.getVisuals().activeCount());
                if(now-began>=duration/3.0*1e9) {
                    long sum=intervals.stream().mapToLong(Long::longValue).sum();Collections.sort(intervals);
                    String line=String.format(Locale.ROOT,"%s / %dx%d / five Hard / High / %.1f wall seconds: %.1f pulses/s; p95 %.2f ms; p99 %.2f ms; max %.2f ms; heap observed <= %.1f MiB; particles <= %d; regen tank-frames %d; resets %d%n",maps[mapIndex],sizes[mapIndex][0],sizes[mapIndex][1],(now-began)/1e9,intervals.size()*1e9/sum,intervals.get((int)(intervals.size()*.95))/1e6,intervals.get((int)(intervals.size()*.99))/1e6,intervals.get(intervals.size()-1)/1e6,peakHeap/1048576.0,maxParticles,healingFrames,resets);
                    Files.writeString(output,line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);System.out.print(line);
                    if(++mapIndex==3){stop();scenes.closeAudio();stage.close();Platform.exit();return;}configure();
                }
            }catch(Throwable ex){failure=ex;stop();scenes.closeAudio();stage.close();Platform.exit();}finally{stepping=false;}
        }}.start();
    }
    private void seed(){for(Tank tank:screen.worldForVerification().getTanks()){tank.takeDamage(tank.getMaxHealth()*.55);tank.updateRegeneration(5.9,RegenerationRules.DEFAULT);}}
    private void configure(){
        stage.setX(0);stage.setY(0);stage.setWidth(sizes[mapIndex][0]);stage.setHeight(sizes[mapIndex][1]);scenes.setSelectedArena(maps[mapIndex]);screen=new GameScreen(scenes);stage.getScene().setRoot(screen.getView());stage.toFront();stage.requestFocus();seed();
        began=System.nanoTime();previous=0;peakHeap=0;lastBurst=0;resets=0;healingFrames=0;maxParticles=0;intervals.clear();
    }
    @Override public void stop(){if(failure!=null)throw new RuntimeException("Real-time soak failed",failure);}
}
