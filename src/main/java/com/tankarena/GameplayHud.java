package com.tankarena;

import javafx.geometry.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;

/** Compact real-state telemetry shared by solo and multiplayer gameplay screens. */
final class GameplayHud extends VBox {
    private final Label vehicle=new Label(),health=new Label(),armor=new Label(),timer=new Label(),kills=new Label(),boosts=new Label(),context=new Label();
    private final ProgressBar healthBar=new ProgressBar(1),reload=new ProgressBar(1);
    private final Label weapon=new Label("CANNON READY");
    private final Label regeneration=new Label();
    GameplayHud() {
        super(7);getStyleClass().add("combat-hud");
        vehicle.getStyleClass().add("hud-vehicle");health.getStyleClass().add("hud-number");timer.getStyleClass().add("hud-number");kills.getStyleClass().add("hud-number");
        armor.getStyleClass().add("hud-small");
        healthBar.setPrefWidth(145);healthBar.setMaxWidth(145);reload.setPrefWidth(125);reload.setMaxWidth(125);
        reload.getStyleClass().add("reload-bar");
        FlowPane row=new FlowPane(Orientation.HORIZONTAL,20,7);row.setAlignment(Pos.CENTER_LEFT);
        row.getChildren().addAll(new VBox(3,vehicle,context),new VBox(3,new HBox(9,health,armor),healthBar),new VBox(3,new Label("BATTLE TIME"),timer),
                new VBox(3,new Label("ELIMINATIONS"),kills),new VBox(3,weapon,reload));
        boosts.getStyleClass().add("hud-boosts");regeneration.getStyleClass().add("hud-regeneration");getChildren().addAll(row,new HBox(14,boosts,regeneration));
    }
    void update(GameWorld world,int id,double seconds,String description,boolean reducedMotion) {
        Tank tank=world.getTank(id-1);if(tank==null)return;
        vehicle.setText(tank.getType().name()+" / YOU");context.setText(description);
        health.setText((int)tank.getHealth()+" / "+(int)tank.getMaxHealth()+" HP");
        double target=tank.getHealth()/tank.getMaxHealth(),previous=healthBar.getProgress();
        healthBar.setProgress(reducedMotion||target<previous||Math.abs(target-previous)<.0001?target:previous+(target-previous)*.25);
        regeneration.setText(tank.isRegenerating()?"+ REGENERATING":"");
        armor.setText(tank.hasBoost(PowerUpType.SHIELD)?"SHIELD ACTIVE":"ARMOR / "+tank.getType().name());
        long total=(long)seconds;timer.setText(String.format("%02d:%02d",total/60,total%60));
        kills.setText(Integer.toString(world.getKills(id-1)));
        double remaining=world.getPlayerFireTimer(id-1);if(id==1&&world.getBotCount()>0)remaining=world.getPlayerFireTimer();
        reload.setProgress(Math.max(0,Math.min(1,1-remaining/tank.effectiveCooldown())));
        weapon.setText(remaining>.01?String.format("RELOADING / %.1fs",remaining):"CANNON READY");
        boosts.setText(world.getTankBoostText(id-1).equals("NONE")?"NO ACTIVE BOOSTS  ·  COLLECT FIELD SUPPLIES":world.getTankBoostText(id-1));
    }
}
