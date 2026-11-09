package com.tankarena;

import javafx.animation.AnimationTimer;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in desktop verification: real lobby, six TCP clients, resize screenshots and pulse measurements. */
public final class RenderVerification extends Application {
    private Stage stage;private SceneManager scenes;private int phase, frame, size;
    private long startTime, previous, deadline;
    private final int[][] sizes={{900,600},{1280,800},{1920,1080}};
    private final List<MultiplayerClient> guests=new CopyOnWriteArrayList<>();
    private final List<Long> intervals=new ArrayList<>();
    private volatile boolean guestsReady;
    private Throwable failure;
    private final Path output=Path.of("verification");
    public static void main(String[] args){Application.launch(args);}
    @Override public void start(Stage window)throws Exception {
        stage=window;Files.createDirectories(output);scenes=new SceneManager(stage);stage.setTitle("Tank Arena / automated verification");stage.show();scenes.showNetworkLobby();
        button("CREATE ROOM").fire();deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(40);
        new AnimationTimer(){public void handle(long now){
            try{
                if(now>deadline)throw new AssertionError("Desktop verification timed out in phase "+phase);
                step(now);
            }catch(Throwable ex){failure=ex;ex.printStackTrace();stop();cleanup();Platform.exit();}
            if(phase==9){stop();cleanup();Platform.exit();}
        }}.start();
    }
    private void step(long now)throws Exception {
        if(phase==0) {
            MultiplayerServer server=scenes.getMultiplayerServer();if(server==null)return;
            List<GameRoom> rooms=server.getRoomManager().getAllRooms();if(rooms.isEmpty() || rooms.get(0).getPlayerCount()!=1)return;
            GameRoom room=rooms.get(0);phase=1;
            CompletableFuture.runAsync(()->{
                try{
                    for(int i=0;i<5;i++) {
                        MultiplayerClient client=new MultiplayerClient("127.0.0.1",server.getPort(),message->{});guests.add(client);client.joinRoom(room.getRoomCode(),TankType.values()[(i+1)%4]);
                        int expected=i+2;long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                        while(room.getPlayerCount()!=expected && System.nanoTime()<until)Thread.sleep(10);
                        if(room.getPlayerCount()!=expected)throw new AssertionError("Guest failed to join");client.setName("Pilot "+expected);
                    }guestsReady=true;
                }catch(Exception ex){failure=ex;}
            });
        }else if(phase==1) {
            if(failure!=null)throw new AssertionError(failure);if(!guestsReady)return;
            resize(0);phase=2;frame=0;
        }else if(phase==2) {
            if(++frame<25)return;
            if(scenesRoot().lookupAll(".player-card").size()!=6)throw new AssertionError("Six lobby cards not rendered");
            if(scenesRoot().lookupAll(".label").stream().noneMatch(n->n instanceof javafx.scene.control.Label l && l.getText().equals("CONNECTED / LOCAL SERVICE")))
                throw new AssertionError("Lobby transport status does not reflect the connection");
            save("lobby-"+sizes[size][0]+"x"+sizes[size][1]);
            if(++size<3){resize(size);frame=0;}else{
                size=1;resize(size);scenes.getMultiplayerClient().ready();for(MultiplayerClient guest:guests)guest.ready();phase=3;
            }
        }else if(phase==3) {
            Button launch=button("START MATCH");if(launch.isDisabled())return;launch.fire();phase=4;
        }else if(phase==4) {
            if(scenesRoot().lookupAll(".score-card").size()!=6)return;
            size=0;resize(size);phase=5;frame=0;previous=0;startTime=now;intervals.clear();
        }else if(phase==5) {
            frame++;
            if(frame>30 && previous!=0)intervals.add(now-previous);previous=now;
            if(frame<210)return;
            save("match-"+sizes[size][0]+"x"+sizes[size][1]);
            long total=intervals.stream().mapToLong(Long::longValue).sum();Collections.sort(intervals);
            String line=String.format(Locale.ROOT,"%dx%d: %.1f pulses/s; p95 frame %.2f ms, p99 %.2f ms%n",sizes[size][0],sizes[size][1],intervals.size()*1e9/total,intervals.get((int)(intervals.size()*.95))/1e6,intervals.get((int)(intervals.size()*.99))/1e6);
            System.out.print(line);Files.writeString(output.resolve("render-benchmark.txt"),line,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            if(++size<3){resize(size);frame=0;previous=0;intervals.clear();}else{
                // Disconnect every guest; the actual server must deliver the host's victory overlay.
                for(MultiplayerClient guest:guests)guest.close();phase=6;frame=0;
            }
        }else if(phase==6) {
            if(++frame<40)return;
            if(scenesRoot().lookupAll(".game-overlay-title").stream().noneMatch(n->n instanceof javafx.scene.control.Label l && l.getText().equals("VICTORY")))throw new AssertionError("Victory overlay not delivered");
            save("victory");scenes.showGarage();phase=7;frame=0;
        }else if(phase==7) {
            if(++frame<25)return;save("single-player-garage");scenes.showGame();phase=8;frame=0;
        }else if(phase==8) {
            if(++frame<40)return;save("single-player-match");
            for(ArenaMap map:new ArenaMap[]{ArenaMap.INDUSTRIAL_WARZONE,ArenaMap.DESERT_OUTPOST,ArenaMap.URBAN_RUINS}) {
                javafx.scene.canvas.Canvas overview=new javafx.scene.canvas.Canvas(900,660);
                var graphics=overview.getGraphicsContext2D();graphics.setFill(javafx.scene.paint.Color.web("#101717"));graphics.fillRect(0,0,900,660);
                double scale=Math.min(900/map.getWidth(),660/map.getHeight());graphics.translate((900-map.getWidth()*scale)/2,(660-map.getHeight()*scale)/2);graphics.scale(scale,scale);
                new GameWorld(Collections.nCopies(6,TankType.ASSAULT),map).render(graphics);saveNode(overview,map.name().toLowerCase()+"-overview");
            }
            System.out.println("Desktop lobby, six-client match, victory, single-player navigation and three map overviews verified.");phase=9;
        }
    }
    private void resize(int index){stage.setWidth(sizes[index][0]);stage.setHeight(sizes[index][1]);}
    private Parent scenesRoot(){return stage.getScene().getRoot();}
    private Button button(String text){scenesRoot().applyCss();scenesRoot().layout();return scenesRoot().lookupAll(".button").stream().filter(n->n instanceof Button b && b.getText().equals(text)).map(n->(Button)n).findFirst().orElseThrow(()->new AssertionError("Button missing: "+text));}
    private void save(String name)throws Exception {
        Parent root=scenesRoot();root.applyCss();root.layout();saveNode(root,name);
    }
    private void saveNode(Node node,String name)throws Exception {
        WritableImage image=node.snapshot(null,null);
        int width=(int)image.getWidth(),height=(int)image.getHeight();BufferedImage bitmap=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<height;y++)for(int x=0;x<width;x++)bitmap.setRGB(x,y,image.getPixelReader().getArgb(x,y));
        ImageIO.write(bitmap,"png",output.resolve(name+".png").toFile());
    }
    private void cleanup(){guests.forEach(MultiplayerClient::close);scenes.closeMultiplayer();scenes.closeAudio();stage.close();}
    @Override public void stop(){if(failure!=null)throw new RuntimeException("Desktop verification failed",failure);}
}
