package com.tankarena;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.util.StringConverter;
import java.util.ArrayList;
import java.util.List;

/** Server-driven six-slot lobby; JavaFX state belongs to the application thread. */
final class NetworkLobbyScreen {
    private final SceneManager scenes;
    private final BorderPane root = ScreenLayout.create("OPERATIONS ROOM", "MULTIPLAYER / 2–6 HUMAN PLAYERS / FREE FOR ALL");
    private final Label status = new Label("Create a room or enter an invitation to join.");
    private final Label connection = new Label("OFFLINE"), count = new Label("0 / 6"), mapDescription = new Label();
    private final TextField roomInput = new TextField(), nameInput = new TextField();
    private final ComboBox<TankType> tankSelector = new ComboBox<>();
    private final ComboBox<ArenaMap> arenaSelector = new ComboBox<>();
    private final Canvas preview = new Canvas(270,170);
    private final GridPane roster = new GridPane();
    private final List<VBox> cards = new ArrayList<>();
    private final Button ready = button("READY", "button-primary"), start = button("START MATCH", "button-primary");
    private String code = "";
    private int myId = 1, hostId = 1;
    private boolean amReady, syncing, inRoom, connecting, disposed;

    NetworkLobbyScreen(SceneManager scenes) { this.scenes=scenes; }
    Parent getView() {
        tankSelector.getItems().setAll(TankType.values());tankSelector.setValue(scenes.getSelectedTankType());
        arenaSelector.getItems().setAll(ArenaMap.values());arenaSelector.setValue(ArenaMap.INDUSTRIAL_WARZONE);
        arenaSelector.setConverter(new StringConverter<>() {
            public String toString(ArenaMap map){return map==null?"":map.getName();}
            public ArenaMap fromString(String value){return null;}
        });
        nameInput.setText(scenes.getPlayerName());nameInput.setPromptText("Commander name");nameInput.setPrefColumnCount(14);
        roomInput.setPromptText("Room code or tankarena:// invitation");roomInput.setPrefColumnCount(24);
        tankSelector.setOnAction(e->{
            if(syncing || tankSelector.getValue()==null)return;
            scenes.setSelectedTankType(tankSelector.getValue());
            if(inRoom)scenes.getMultiplayerClient().selectTank(tankSelector.getValue());
        });
        arenaSelector.setOnAction(e->{updatePreview();if(!syncing && inRoom && myId==hostId)scenes.getMultiplayerClient().selectArena(arenaSelector.getValue());});
        ready.setOnAction(e->{if(inRoom)scenes.getMultiplayerClient().setReady(!amReady);});
        start.setOnAction(e->{if(inRoom && myId==hostId)scenes.getMultiplayerClient().startMatch();});
        status.setWrapText(true);status.getStyleClass().add("muted-text");connection.getStyleClass().add("eyebrow");
        root.widthProperty().addListener((p,o,n)->layoutCards());
        root.sceneProperty().addListener((p,old,scene)->{if(old!=null && scene==null)disposed=true;});
        root.setBottom(ScreenLayout.footer(ScreenLayout.backButton(()->{leave();scenes.showGameModes();},"BACK TO MODES"),"ROOM INVITATIONS / LAST TANK STANDING"));
        showEntry();return root;
    }
    private void showEntry() {
        inRoom=false;
        Button create=button("CREATE ROOM","button-primary"),join=button("JOIN ROOM","button-secondary"),paste=button("PASTE INVITE","button-secondary");
        create.setOnAction(e->connect(true));join.setOnAction(e->connect(false));
        paste.setOnAction(e->{if(Clipboard.getSystemClipboard().hasString())roomInput.setText(Clipboard.getSystemClipboard().getString());});
        Label heading=new Label("ASSEMBLE YOUR SQUAD");heading.getStyleClass().add("section-title");
        VBox panel=new VBox(16,heading,new Label("COMMANDER"),nameInput,new Label("TANK CLASS"),tankSelector,create,roomInput,new HBox(10,join,paste),connection,status);
        panel.setPadding(new Insets(24));panel.setMaxWidth(470);panel.getStyleClass().add("panel");root.setCenter(scroll(panel));
    }
    private void connect(boolean create) {
        if(connecting)return;
        String roomCode=RoomManager.extractCode(roomInput.getText());
        if(!create && roomCode.length()!=6){status.setText("Enter a six-character room code or invitation.");return;}
        scenes.setPlayerName(GameRoom.sanitizeName(nameInput.getText(),myId));TankType tank=tankSelector.getValue();
        connecting=true;connection.setText("CONNECTING…");status.setText("Contacting Tank Arena service…");
        Thread worker=new Thread(()->{
            try {
                MultiplayerClient client=scenes.getMultiplayerClient();
                if(client==null || !client.isConnected()) {
                    NetworkConfiguration config=NetworkConfiguration.load(false);
                    if(!config.production() && scenes.getMultiplayerServer()==null) {
                        MultiplayerServer server=new MultiplayerServer(config);
                        try{server.start();scenes.setMultiplayerServer(server);}catch(java.net.BindException alreadyRunning){server.close();}
                    }
                    client=new MultiplayerClient(config,this::onMessage);
                }
                MultiplayerClient connected=client;
                Platform.runLater(()->{
                    connecting=false;if(disposed){connected.close();return;}
                    scenes.setMultiplayerClient(connected);connected.setListener(this::onMessage);connection.setText(connected.isSecure()?"CONNECTED / TLS SERVICE":"CONNECTED / LOCAL SERVICE");
                    if(create)connected.createRoom(tank,ArenaMap.INDUSTRIAL_WARZONE);else connected.joinRoom(roomCode,tank);
                });
            }catch(Exception ex){Platform.runLater(()->{connecting=false;connection.setText("OFFLINE");status.setText("Connection unavailable. Check the service configuration.");});}
        },"tank-arena-connect");worker.setDaemon(true);worker.start();
    }
    private void showRoom() {
        inRoom=true;Label room=new Label("ROOM "+code);room.getStyleClass().add("section-title");
        Button copy=button("COPY INVITE","button-secondary"),leave=button("LEAVE ROOM","button-secondary");
        copy.setOnAction(e->{ClipboardContent content=new ClipboardContent();content.putString(RoomManager.createInviteLink(code));Clipboard.getSystemClipboard().setContent(content);status.setText("Invitation copied.");});
        leave.setOnAction(e->{leave();showEntry();});
        Label mapHeading=new Label("BATTLEFIELD INTELLIGENCE");mapHeading.getStyleClass().add("eyebrow");mapDescription.setWrapText(true);
        VBox mapPanel=new VBox(10,mapHeading,preview,arenaSelector,mapDescription);mapPanel.getStyleClass().add("lobby-panel");
        Label explanation=new Label("Ready up after selecting your tank. Changing the map resets everyone's readiness.");explanation.setWrapText(true);
        VBox loadout=new VBox(10,new Label("YOUR TANK CLASS"),tankSelector,explanation);loadout.getStyleClass().add("lobby-panel");HBox.setHgrow(loadout,Priority.ALWAYS);
        roster.setHgap(12);roster.setVgap(12);
        VBox content=new VBox(16,new HBox(18,room,count,connection,copy),roster,new HBox(14,mapPanel,loadout));
        content.setPadding(new Insets(16,32,24,32));content.setMaxWidth(1160);
        VBox controls=new VBox(8,new HBox(12,ready,start,leave),status);controls.setPadding(new Insets(10,32,12,32));
        BorderPane layout=new BorderPane(scroll(content));layout.setBottom(controls);root.setCenter(layout);updatePreview();
    }
    private void onMessage(String message) {
        Platform.runLater(()->{
            if(disposed)return;
            try {
                if(message.startsWith("ROOM_CREATED|") || message.startsWith("ROOM_JOINED|")) {
                    String[] f=message.split("\\|");code=f[1];myId=Integer.parseInt(f[2]);showRoom();scenes.getMultiplayerClient().setName(scenes.getPlayerName());
                }else if(message.startsWith("ROOM_STATE|")) {if(inRoom)applyRoom(message);
                }else if(message.startsWith("COUNTDOWN|")) {
                    start.setDisable(true);ready.setDisable(true);tankSelector.setDisable(true);arenaSelector.setDisable(true);status.setText("DEPLOYMENT / "+message.substring(10));
                }else if(message.startsWith("START|")) {
                    String[] f=message.split("\\|",-1);List<TankType> types=new ArrayList<>();
                    for(int i=2;i<f.length;i++)types.add("NONE".equals(f[i])?null:TankType.valueOf(f[i]));
                    scenes.setNetworkTanks(types);scenes.setSelectedArena(ArenaMap.valueOf(f[1]));scenes.showMultiplayerGame(myId);
                }else if(message.startsWith("REJECT|") || message.startsWith("ERROR|")) {status.setText(publicError(message));
                }else if(message.equals("DISCONNECTED")) {connection.setText("DISCONNECTED");showEntry();status.setText("Connection to the service was lost.");}
            }catch(RuntimeException ex){status.setText("Invalid lobby message received.");}
        });
    }
    static String publicError(String message) {
        return switch(message) {
            case "REJECT|FULL" -> "This room is full.";
            case "REJECT|INVALID_ROOM" -> "Room not found.";
            case "REJECT|MATCH_IN_PROGRESS" -> "The match is already starting or in progress.";
            case "ERROR|CANNOT_START" -> "Only the host can start when all players are ready.";
            case "ERROR|ALREADY_IN_ROOM" -> "Leave the current room before joining another.";
            default -> "The service could not accept that request.";
        };
    }
    private void applyRoom(String message) {
        String[] f=message.split("\\|",-1);if(f.length<6 || !f[1].equals(code))return;
        hostId=Integer.parseInt(f[3]);int playerCount=Integer.parseInt(f[4]);syncing=true;
        try{arenaSelector.setValue(ArenaMap.valueOf(f[2]));}finally{syncing=false;}
        ready.setDisable(false);tankSelector.setDisable(false);arenaSelector.setDisable(myId!=hostId);count.setText(playerCount+" / "+GameRoom.MAX_PLAYERS);
        String[][] members=new String[GameRoom.MAX_PLAYERS][];boolean allReady=playerCount>=2;
        for(String entry:f[5].split(";")) {
            if(entry.isEmpty())continue;String[] data=entry.split(",",-1);int id=Integer.parseInt(data[0]);if(id<1 || id>GameRoom.MAX_PLAYERS || data.length<3)return;
            members[id-1]=data;allReady&="1".equals(data[2]);
            if(id==myId){amReady="1".equals(data[2]);syncing=true;try{tankSelector.setValue(TankType.valueOf(data[1]));}finally{syncing=false;}}
            scenes.setNetworkName(id,data.length>3?data[3]:"Player "+id);
        }
        cards.clear();
        for(int slot=0;slot<GameRoom.MAX_PLAYERS;slot++) {
            String[] data=members[slot];int id=slot+1;
            Label identity=new Label(data==null?"SLOT 0"+id:(data.length>3?data[3]:"Player "+id)+(id==myId?" / YOU":""));
            identity.setStyle("-fx-text-fill: "+PlayerPalette.css(slot)+"; -fx-font-weight: bold;");
            Label role=new Label(data==null?"OPEN POSITION":data[1]+(id==hostId?" / HOST":""));
            Label state=new Label(data==null?"AWAITING CONNECTION":("1".equals(data[2])?"● READY":"● NOT READY"));
            state.getStyleClass().add(data!=null && "1".equals(data[2])?"ready-state":"muted-text");
            VBox card=new VBox(8,identity,role,state,new Label(data==null?"Invite a commander":"CONNECTED / P"+id));
            card.getStyleClass().add(data==null?"player-card-empty":"player-card");card.setMinWidth(0);card.setMaxWidth(Double.MAX_VALUE);cards.add(card);
        }
        layoutCards();ready.setText(amReady?"UNREADY":"READY");start.setVisible(myId==hostId);start.setManaged(myId==hostId);
        start.setDisable(!allReady || myId!=hostId || !scenes.getMultiplayerClient().isConnected());
        status.setText(allReady?"All commanders ready. Host can launch.":"Waiting for at least two commanders and all ready states.");
        connection.setText(scenes.getMultiplayerClient().isSecure()?"CONNECTED / TLS SERVICE":"CONNECTED / LOCAL SERVICE");
    }
    private void layoutCards() {
        int cols=root.getWidth()>=1000?3:2;roster.getChildren().clear();roster.getColumnConstraints().clear();
        for(int i=0;i<cols;i++){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(100.0/cols);c.setHgrow(Priority.ALWAYS);roster.getColumnConstraints().add(c);}
        for(int i=0;i<cards.size();i++)roster.add(cards.get(i),i%cols,i/cols);
    }
    private void updatePreview() {
        ArenaMap map=arenaSelector.getValue();if(map==null)return;map.renderPreview(preview.getGraphicsContext2D(),preview.getWidth(),preview.getHeight());
        mapDescription.setText(map.getName()+" / "+(int)map.getWidth()+" × "+(int)map.getHeight()+"\n"+map.getDescription());
    }
    private void leave(){if(inRoom && scenes.getMultiplayerClient()!=null)scenes.getMultiplayerClient().leaveRoom();inRoom=false;amReady=false;}
    private static ScrollPane scroll(Region content){ScrollPane s=new ScrollPane(content);s.setFitToWidth(true);s.setStyle("-fx-background-color: transparent; -fx-background: transparent;");return s;}
    private static Button button(String text,String style){Button b=new Button(text);b.getStyleClass().addAll("menu-button",style);return b;}
}
