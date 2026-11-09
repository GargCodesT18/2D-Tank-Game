package com.tankarena;

import javafx.animation.AnimationTimer;
import javafx.application.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.stage.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Opt-in interactive verification. Final worlds are prepared in test code, never via a production backdoor. */
public final class V13DesktopVerification extends Application {
    private Stage stage;private SceneManager scenes;private GameScreen solo;private MultiplayerServer server;
    private final List<Peer> peers=new CopyOnWriteArrayList<>();
    private volatile GameRoom room;private volatile boolean connected;private volatile Throwable failure;
    private int scenario,phase,frames,keySteps;private long deadline,phaseAt,keyboardDeadline,lastProgress;private boolean stepping,keysChecked;
    private MatchResultsView view;private double healthBefore;private String frozen;
    private final Path output=Path.of("verification/v1.3/results");
    private final int[][] sizes={{900,600},{1280,800},{1920,1080}};
    private final List<TankType> types=List.of(TankType.ASSAULT,TankType.SCOUT,TankType.GUARDIAN,TankType.SNIPER,TankType.SCOUT,TankType.ASSAULT);
    public static void main(String[] args){launch(args);}
    @Override public void start(Stage stage)throws Exception {
        System.out.println("Starting v1.3 native desktop verification");
        this.stage=stage;Files.createDirectories(output);scenes=new SceneManager(stage);scenes.setFullscreen(false);
        stage.getScene().addEventFilter(javafx.scene.input.KeyEvent.ANY,event->{if(Set.of(javafx.scene.input.KeyCode.W,javafx.scene.input.KeyCode.A,javafx.scene.input.KeyCode.S,javafx.scene.input.KeyCode.D).contains(event.getCode()))event.consume();});
        stage.setTitle("Tank Arena / v1.3 verification");stage.show();deadline=System.nanoTime()+180_000_000_000L;prepare();
        new AnimationTimer(){@Override public void handle(long now){
            if(stepping)return;stepping=true;
            try{if(now-lastProgress>5_000_000_000L){System.out.println("Progress: scenario "+scenario+", phase "+phase+", focused="+stage.isFocused()+", solo paused="+(solo!=null&&solo.sessionForVerification().paused()));lastProgress=now;}if(failure!=null)throw new AssertionError(failure);if(now>deadline)throw new AssertionError("Timeout scenario "+scenario+" phase "+phase);step(now);}
            catch(Throwable ex){failure=ex;System.err.println("v1.3 desktop failure: "+ex.getClass().getSimpleName()+" / "+ex.getMessage());stop();cleanup();Platform.exit();}
            finally{stepping=false;}
            if(phase==99){stop();cleanup();Platform.exit();}
        }}.start();
    }
    private int outcome(){return (scenario%9)/3;}
    private void prepare()throws Exception {
        stage.getScene().setRoot(new StackPane());closePeers();connected=false;room=null;view=null;keysChecked=false;
        int[] size=sizes[scenario%3];stage.setMaximized(false);stage.setX(0);stage.setY(0);stage.setWidth(size[0]);stage.setHeight(size[1]);stage.toFront();stage.requestFocus();
        scenes.setSelectedArena(new ArenaMap[]{ArenaMap.INDUSTRIAL_WARZONE,ArenaMap.DESERT_OUTPOST,ArenaMap.URBAN_RUINS}[outcome()]);
        scenes.setDifficulty(DifficultyProfile.HARD);scenes.setEnemyCount(5);scenes.setReducedMotion(scenario%2==1);frames=0;phase=0;
        if(scenario<9){solo=new GameScreen(scenes);stage.getScene().setRoot(solo.getView());}
        else {
            server=new MultiplayerServer(0);server.start();
            Thread connector=new Thread(()->{
                try {
                    Peer host=new Peer(server.getPort());peers.add(host);host.client.createRoom(types.get(0),scenes.getSelectedArena());String code=host.await("ROOM_CREATED|").split("\\|")[1];
                    for(int n=1;n<6;n++){Peer peer=new Peer(server.getPort());peers.add(peer);peer.client.joinRoom(code,types.get(n));peer.await("ROOM_JOINED|");}
                    room=server.getRoomManager().getRoom(code);for(var peer:peers)peer.client.ready();awaitCondition(()->room.canStart(1));host.client.startMatch();host.await("START|");connected=true;
                }catch(Throwable ex){failure=ex;}
            },"v13-test-connector");connector.setDaemon(true);connector.start();
        }
    }
    private void step(long now)throws Exception {
        if(phase==0) {
            if(scenario>=9) {
                if(!connected)return;
                scenes.setMultiplayerClient(peers.get(0).client);scenes.setNetworkTanks(types);for(int n=1;n<=6;n++)scenes.setNetworkName(n,"Pilot "+n);
                scenes.showMultiplayerGame(1);phase=1;frames=0;return;
            }
            if(++frames<35)return;
            if(solo.sessionForVerification().paused()) {
                stage.toFront();stage.requestFocus();
                if(!stage.isFocused())return;
                button(root(),"RESUME").fire();frames=0;return;
            }
            if(!stage.isFocused()){stage.toFront();stage.requestFocus();return;}
            int[] size=sizes[scenario%3];
            if(Math.abs(stage.getWidth()-size[0])>2||Math.abs(stage.getHeight()-size[1])>2){stage.setWidth(size[0]);stage.setHeight(size[1]);return;}
            finishWorld(solo.worldForVerification());phase=2;phaseAt=now;
        }else if(phase==1) {
            if(++frames<35)return;check(root().lookupAll(".score-card").size()==6,"Six-player screen missing");
            GameWorld finalWorld=new GameWorld(types,scenes.getSelectedArena());finishWorld(finalWorld);room.setWorld(finalWorld);phase=2;phaseAt=now;
        }else if(phase==2) {
            if(scenario<9&&solo.sessionForVerification().paused()&&root().lookup(".game-overlay")!=null&&root().lookup(".game-overlay").isVisible()) {
                stage.toFront();stage.requestFocus();if(stage.isFocused())button(root(),"RESUME").fire();
            }
            Node found=root().lookup(".match-results");if(found==null)return;view=(MatchResultsView)found;phase=3;phaseAt=now;
        }else if(phase==3) {
            if(now-phaseAt<850_000_000L)return;
            if(!keysChecked){button(view,"PLAY AGAIN").requestFocus();phase=30;frames=0;keySteps=0;keyboardDeadline=now+5_000_000_000L;Platform.runLater(()->{stage.toFront();stage.requestFocus();});return;}
            int[] size=sizes[scenario%3];
            if(stage.isMaximized()||stage.getScene().getWidth()>size[0]+1||stage.getScene().getHeight()>size[1]+1){stage.setMaximized(false);stage.setWidth(size[0]);stage.setHeight(size[1]);phaseAt=now;return;}
            check(stage.getScene().getWidth()>=size[0]-30&&stage.getScene().getHeight()>=size[1]-65,"Operating system constrained the requested viewport");
            String expected=MatchResult.Outcome.values()[outcome()].name();
            check(view.lookupAll(".result-title").stream().anyMatch(n->n instanceof Label l&&l.getText().equals(expected)),"Wrong outcome "+expected);
            check(view.lookupAll(".result-metric").size()==6,"Missing real statistics cards");
            check(view.lookupAll(".result-local").size()==6,"Local row highlight missing");
            for(String text:List.of("PLAY AGAIN","SETTINGS","MAIN MENU")) {
                Button button=button(view,text);var bounds=button.localToScene(button.getBoundsInLocal());
                check(bounds.getMinY()>=0&&bounds.getMaxY()<=stage.getScene().getHeight()+1,"Result action clipped: "+text);check(button.isFocusTraversable(),"Keyboard focus unavailable");
            }
            save((scenario<9?"solo-":"multiplayer-")+expected.toLowerCase()+"-"+sizes[scenario%3][0]+"x"+sizes[scenario%3][1]);
            if(scenario==0||scenario==9) {
                boolean reduced=scenes.isReducedMotion();button(view,"SETTINGS").fire();
                Platform.runLater(()->{for(Window window:Window.getWindows().toArray(Window[]::new))if(window!=stage&&window.getScene()!=null&&window.getScene().getRoot() instanceof DialogPane pane){
                    pane.lookupAll(".check-box").stream().filter(n->n instanceof CheckBox c&&c.getText().equals("Reduced motion")).map(n->(CheckBox)n).findFirst().orElseThrow().fire();((Button)pane.lookupButton(ButtonType.CLOSE)).fire();
                }check(scenes.isReducedMotion()!=reduced,"Result settings did not apply");});
            }
            phase=4;phaseAt=now;
        }else if(phase==4) {
            if(now-phaseAt<200_000_000L)return;
            if(scenario%2==0) {
                button(view,"PLAY AGAIN").fire();check(view.isClosed(),"Replay did not release result animations");
                if(scenario<9){check(solo.worldForVerification().getPlayerHealth()==solo.worldForVerification().getPlayerMaxHealth(),"Replay did not reset HP");check(solo.sessionForVerification().elapsed()<.2,"Replay did not reset timer");}
                else {root().applyCss();root().layout();check(root().lookupAll(".button").stream().anyMatch(n->n instanceof Button b&&b.getText().equals("CREATE ROOM")),"Multiplayer replay failed to return to lobby");}
            }else{button(view,"MAIN MENU").fire();check(view.isClosed(),"Navigation did not release result animations");}
            System.out.println("Verified "+(scenario<9?"solo":"multiplayer")+" "+MatchResult.Outcome.values()[outcome()]+" at "+sizes[scenario%3][0]+"x"+sizes[scenario%3][1]+"; scene "+(int)stage.getScene().getWidth()+"x"+(int)stage.getScene().getHeight());
            if(++scenario<18){prepare();return;}
            stage.getScene().setRoot(new StackPane());closePeers();scenes.setReducedMotion(false);scenes.setSelectedArena(ArenaMap.URBAN_RUINS);solo=new GameScreen(scenes);stage.getScene().setRoot(solo.getView());
            for(Tank tank:solo.worldForVerification().getTanks()){tank.takeDamage(tank.getMaxHealth()*.55);tank.updateRegeneration(5.9,RegenerationRules.DEFAULT);}
            healthBefore=solo.worldForVerification().getPlayerHealth();phase=5;phaseAt=now;stage.requestFocus();
        }else if(phase==5) {
            if(now-phaseAt<1_500_000_000L)return;check(solo.worldForVerification().getPlayerHealth()>healthBefore,"Actual solo clock did not regenerate health");
            check(root().lookupAll(".hud-regeneration").stream().anyMatch(n->n instanceof Label l&&l.getText().contains("REGENERATING")),"Regen HUD missing");save("regenerating-urban");
            button(root(),"PAUSE").fire();frozen=solo.worldForVerification().networkSnapshot(0,false);phase=6;phaseAt=now;
        }else if(phase==6) {
            if(now-phaseAt<400_000_000L)return;check(frozen.equals(solo.worldForVerification().networkSnapshot(0,false)),"Pause did not freeze regeneration");
            phase=7;phaseAt=now;Platform.runLater(()->scenes.setFullscreen(true));
        }else if(phase==7) {
            if(now-phaseAt<600_000_000L)return;check(stage.isFullScreen(),"Fullscreen failed");save("fullscreen-pause");phase=8;phaseAt=now;Platform.runLater(()->scenes.setFullscreen(false));
        }else if(phase==8) {
            if(now-phaseAt<400_000_000L)return;check(!stage.isFullScreen(),"Windowed mode failed");
            String pass="PASS: 18 actual solo/six-client result scenarios, all outcomes/sizes, JavaFX Tab navigation, settings, replay/navigation, animation disposal, regeneration/pause and fullscreen.";
            Files.writeString(output.resolve("pass.txt"),pass);System.out.println(pass);phase=99;
        }else if(phase==30) {
            if(++frames<5)return;
            if(!stage.isFocused()){check(now<keyboardDeadline,"Operating system did not restore window focus for keyboard verification");return;}
            Node focus=stage.getScene().getFocusOwner();boolean inside=false;
            for(Node node=focus;node!=null;node=node.getParent())if(node==view)inside=true;
            check(inside,"Tab navigation escaped the results into the dimmed battlefield controls");
            if(++keySteps<=8){javafx.event.Event.fireEvent(focus,new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED,"","",javafx.scene.input.KeyCode.TAB,false,false,false,false));frames=0;}
            else{keysChecked=true;phase=3;phaseAt=now-1_000_000_000L;}
        }
    }
    private void finishWorld(GameWorld world) {
        for(int n=0;n<world.getTankCount();n++)if(outcome()==2||(outcome()==0?n!=0:n!=world.getTankCount()-1))world.killPlayer(n);
    }
    private Parent root(){return stage.getScene().getRoot();}
    private static Button button(Parent parent,String text){return parent.lookupAll(".button").stream().filter(n->n instanceof Button b&&b.getText().equals(text)).map(n->(Button)n).findFirst().orElseThrow(()->new AssertionError("Missing action "+text));}
    private void save(String name)throws Exception {
        root().applyCss();root().layout();WritableImage snapshot=root().snapshot(null,null);BufferedImage bitmap=new BufferedImage((int)snapshot.getWidth(),(int)snapshot.getHeight(),BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++)bitmap.setRGB(x,y,snapshot.getPixelReader().getArgb(x,y));ImageIO.write(bitmap,"png",output.resolve(name+".png").toFile());
    }
    private void closePeers(){scenes.closeMultiplayer();for(var peer:peers)peer.close();peers.clear();if(server!=null){server.close();server=null;}}
    private void cleanup(){closePeers();scenes.closeAudio();stage.close();}
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static void awaitCondition(java.util.function.BooleanSupplier condition)throws Exception {
        long until=System.nanoTime()+6_000_000_000L;while(System.nanoTime()<until){if(condition.getAsBoolean())return;Thread.sleep(10);}throw new AssertionError("Network fixture timed out");
    }
    private static final class Peer implements AutoCloseable {
        final BlockingQueue<String> messages=new LinkedBlockingQueue<>();final MultiplayerClient client;
        Peer(int port)throws Exception{client=new MultiplayerClient("127.0.0.1",port,messages::add);}
        String await(String prefix)throws Exception{long until=System.nanoTime()+6_000_000_000L;while(System.nanoTime()<until){String message=messages.poll(100,TimeUnit.MILLISECONDS);if(message!=null&&message.startsWith(prefix))return message;}throw new AssertionError("Missing network event "+prefix);}
        public void close(){client.close();}
    }
    @Override public void stop(){if(failure!=null)throw new RuntimeException("v1.3 desktop verification failed",failure);}
}
