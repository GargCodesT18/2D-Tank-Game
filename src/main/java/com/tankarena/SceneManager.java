package com.tankarena;

import javafx.animation.FadeTransition;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.util.Duration;

/** Owns screen changes so each screen can request navigation without owning the window. */
public final class SceneManager {
    private final Stage stage;
    private final Scene scene;
    private final GameAudio audio = new GameAudio();
    private final GamePreferences preferences = new GamePreferences();
    private boolean fullscreen;
    private boolean hasShownScreen;
    private TankType selectedTankType = TankType.ASSAULT;
    private ArenaMap selectedArena = ArenaMap.TRAINING_GROUNDS;
    private volatile MultiplayerServer multiplayerServer;
    private volatile MultiplayerClient multiplayerClient;
    private TankType networkTankOne = TankType.ASSAULT;
    private TankType networkTankTwo = TankType.GUARDIAN;
    private final java.util.List<TankType> networkTanks = new java.util.ArrayList<>();
    private String playerName = "Commander";
    private final String[] networkNames = {"Player 1","Player 2","Player 3","Player 4","Player 5","Player 6"};
    String getPlayerName() { return playerName; }
    void setPlayerName(String name) { playerName = name; }
    void setNetworkName(int id,String name) { if(id>=1 && id<=GameRoom.MAX_PLAYERS) networkNames[id-1]=name; }
    String getNetworkName(int id) { return id>=1 && id<=GameRoom.MAX_PLAYERS ? networkNames[id-1] : "Unknown"; }

    public SceneManager(Stage stage) {
        this.stage = stage;
        scene = new Scene(new javafx.scene.layout.StackPane(), 1280, 800);
        var stylesheet = getClass().getResource("/style.css");
        if (stylesheet == null) {
            throw new IllegalStateException("Could not find /style.css on the classpath.");
        }
        scene.getStylesheets().add(stylesheet.toExternalForm());
        stage.setScene(scene);
        audio.setSoundEffectsEnabled(preferences.flag("effects",true));audio.setMusicEnabled(preferences.flag("music",true));
        updateVolumes();
        fullscreen=preferences.flag("fullscreen",false);stage.setFullScreen(fullscreen);
        playerName=GameRoom.sanitizeName(System.getProperty("tankarena.player.name","Commander"),1);
    }

    public void showMainMenu() { closeMultiplayer(); show(new MainMenu(this).getView()); }
    public void showGameModes() { show(new GameModeScreen(this).getView()); }
    public void showNetworkLobby() { show(new NetworkLobbyScreen(this).getView()); }
    public void showGame() { show(new GameScreen(this).getView()); }
    public void showMultiplayerGame(int playerId) { show(new MultiplayerGameScreen(this, playerId).getView()); }
    public void showGarage() { show(new GarageScreen(this).getView()); }
    public void showHowToPlay() { show(new HowToPlayScreen(this).getView()); }
    public void showSettings() { show(new SettingsScreen(this).getView()); }

    public boolean isFullscreen() {
        return stage.isFullScreen();
    }

    public TankType getSelectedTankType() { return selectedTankType; }
    public ArenaMap getSelectedArena() { return selectedArena; }
    public void setSelectedTankType(TankType tankType) { selectedTankType = tankType; }
    public void setSelectedArena(ArenaMap arena) { selectedArena = arena; }
    void setMultiplayerServer(MultiplayerServer server) {
        if (multiplayerServer != null) multiplayerServer.close();
        multiplayerServer = server;
    }
    MultiplayerServer getMultiplayerServer() { return multiplayerServer; }
    void setMultiplayerClient(MultiplayerClient client) {
        if (multiplayerClient == client) return;
        if (multiplayerClient != null) multiplayerClient.close();
        multiplayerClient = client;
    }
    MultiplayerClient getMultiplayerClient() { return multiplayerClient; }
    void setNetworkTanks(TankType one, TankType two) {
        networkTankOne = one; networkTankTwo = two;
        networkTanks.clear();
        if (one != null) networkTanks.add(one);
        if (two != null) networkTanks.add(two);
    }
    void setNetworkTanks(java.util.List<TankType> types) {
        networkTanks.clear();
        if (types != null) networkTanks.addAll(types);
        if (!networkTanks.isEmpty()) networkTankOne = networkTanks.get(0);
        if (networkTanks.size() > 1) networkTankTwo = networkTanks.get(1);
    }
    java.util.List<TankType> getNetworkTanks() { return java.util.Collections.unmodifiableList(networkTanks); }
    TankType getNetworkTankOne() { return networkTankOne; }
    TankType getNetworkTankTwo() { return networkTankTwo; }
    void closeMultiplayer() {
        if (multiplayerClient != null) multiplayerClient.close();
        multiplayerClient = null;
    }

    public void setFullscreen(boolean fullscreen) {
        this.fullscreen = fullscreen;
        stage.setFullScreen(fullscreen);
        preferences.set("fullscreen",fullscreen);
    }

    public boolean areSoundEffectsEnabled() { return audio.areSoundEffectsEnabled(); }
    public boolean isMusicEnabled() { return audio.isMusicEnabled(); }
    public void setSoundEffectsEnabled(boolean enabled) { audio.setSoundEffectsEnabled(enabled);preferences.set("effects",enabled); }
    public void setMusicEnabled(boolean enabled) { audio.setMusicEnabled(enabled);preferences.set("music",enabled); }
    boolean isReducedMotion(){return preferences.flag("reducedMotion",false);}
    DifficultyProfile getDifficulty(){try{return DifficultyProfile.valueOf(preferences.text("difficulty","NORMAL"));}catch(IllegalArgumentException invalid){return DifficultyProfile.NORMAL;}}
    void setDifficulty(DifficultyProfile difficulty){preferences.set("difficulty",difficulty.name());}
    int getEnemyCount(){try{return Math.max(1,Math.min(5,Integer.parseInt(preferences.text("enemyCount","1"))));}catch(NumberFormatException invalid){return 1;}}
    void setEnemyCount(int count){preferences.set("enemyCount",Math.max(1,Math.min(5,count)));}
    GraphicsQuality getGraphicsQuality(){try{return GraphicsQuality.valueOf(preferences.text("graphicsQuality","MEDIUM"));}catch(IllegalArgumentException invalid){return GraphicsQuality.MEDIUM;}}
    void setGraphicsQuality(GraphicsQuality quality){preferences.set("graphicsQuality",quality.name());}
    boolean isCameraShake(){return preferences.flag("cameraShake",true);}
    void setCameraShake(boolean enabled){preferences.set("cameraShake",enabled);}
    void setReducedMotion(boolean value){preferences.set("reducedMotion",value);}
    boolean supportsVolume(){return audio.supportsVolume();}
    double getVolume(String key){return preferences.volume(key);}
    void setVolume(String key,double value){preferences.set(key,value);updateVolumes();}
    private void updateVolumes(){audio.setVolumes(preferences.volume("masterVolume"),preferences.volume("musicVolume"),preferences.volume("effectsVolume"));}
    public void playSoundEffect(String effect) { audio.play(effect); }
    public void closeAudio() { audio.close(); if (multiplayerServer != null) multiplayerServer.close(); }

    public void exit() {
        closeMultiplayer();
        closeAudio();
        stage.close();
    }

    private void show(Parent view) {
        if (hasShownScreen) audio.play("click");
        hasShownScreen = true;
        view.setOpacity(0);
        scene.setRoot(view);
        if(isReducedMotion()){view.setOpacity(1);return;}
        FadeTransition fade = new FadeTransition(Duration.millis(220), view);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.play();
    }
}
