package com.tankarena;

import javafx.animation.*;
import javafx.application.Platform;
import javafx.geometry.*;
import javafx.scene.canvas.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.util.Duration;

/** Shared responsive after-action presentation. Owns and disposes every animation it starts. */
final class MatchResultsView extends StackPane implements AutoCloseable {
    private final SceneManager scenes;
    private final MatchResult result;
    private final Canvas emblem=new Canvas(130,94);
    private final Label title;
    private final ParallelTransition intro;
    private final AnimationTimer particles;
    private final FrameClock clock=new FrameClock();
    private double time;
    private boolean closed,inFrame;
    MatchResultsView(SceneManager scenes,MatchResult result,Runnable replay) {
        this.scenes=scenes;this.result=result;
        getStyleClass().addAll("match-results","result-"+result.outcome().name().toLowerCase());
        setPadding(new Insets(18));
        BorderPane card=new BorderPane();card.getStyleClass().add("result-card");card.setMaxSize(1100,840);card.setMinSize(0,0);
        title=label(result.outcome().name(),"result-title");title.getStyleClass().add("game-overlay-title");
        String subtitle=switch(result.outcome()) {
            case VICTORY->"FIELD SECURED / "+result.winnerName()+" prevails";
            case DEFEAT->result.winnerId()>0?"FIELD LOST / "+result.winnerName()+" prevails":"FIELD LOST / Hostiles remain";
            case DRAW->"NO SOLE SURVIVOR / The battlefield falls silent";
        };
        Label subtitleLabel=label(subtitle,"result-subtitle");subtitleLabel.setWrapText(true);
        VBox heading=new VBox(5,label("AFTER ACTION / "+result.mode(),"result-eyebrow"),title,subtitleLabel);
        heading.setMinWidth(0);HBox.setHgrow(heading,Priority.ALWAYS);
        HBox header=new HBox(12,emblem,heading);header.setAlignment(Pos.CENTER_LEFT);header.getStyleClass().add("result-header");card.setTop(header);
        VBox body=new VBox(16);body.setPadding(new Insets(8,2,12,2));
        FlowPane overview=new FlowPane(24,10);
        overview.getChildren().addAll(summary("PLATFORM",result.local().type().name()),summary("BATTLEFIELD",result.arena()),summary("BATTLE TIME",formatTime(result.seconds())));
        body.getChildren().add(overview);
        MatchResult.Participant local=result.local();
        GridPane metrics=new GridPane();metrics.setHgap(10);metrics.setVgap(10);
        for(int n=0;n<3;n++){ColumnConstraints column=new ColumnConstraints();column.setPercentWidth(100.0/3);column.setHgrow(Priority.ALWAYS);metrics.getColumnConstraints().add(column);}
        String[] labels={"ELIMINATIONS","DAMAGE DEALT","DAMAGE RECEIVED","ACCURACY","SUPPLIES","WALLS DESTROYED"};
        String[] values={""+local.kills(),number(local.dealt()),number(local.received()),local.accuracy()+"%", ""+local.supplies(),""+local.walls()};
        for(int n=0;n<labels.length;n++) {
            VBox metric=new VBox(3,label(labels[n],"result-metric-label"),label(values[n],"result-metric-value"));metric.getStyleClass().add("result-metric");metric.setMinWidth(0);metrics.add(metric,n%3,n/3);
        }
        body.getChildren().addAll(metrics,label("COMBAT STANDINGS / Equal eliminations and damage share rank","result-section"),scoreboard());
        Label note=label("The winner takes first rank. Other commanders rank by eliminations, then damage dealt; equal totals share a rank.","result-note");note.setWrapText(true);body.getChildren().add(note);
        ScrollPane scroll=new ScrollPane(body);scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);scroll.getStyleClass().add("result-scroll");scroll.setMinHeight(0);card.setCenter(scroll);
        Button play=action("PLAY AGAIN","button-primary",()->{close();replay.run();});play.setDefaultButton(true);
        Button settings=action("SETTINGS","button-secondary",()->CombatSettings.show(scenes,getScene().getWindow()));
        Button menu=action("MAIN MENU","button-secondary",()->{close();scenes.showMainMenu();});
        FlowPane actions=new FlowPane(12,8,play,settings,menu);actions.setAlignment(Pos.CENTER_RIGHT);actions.setPadding(new Insets(14,0,0,0));card.setBottom(actions);
        getChildren().add(card);
        widthProperty().addListener((p,o,n)->{boolean compact=n.doubleValue()<1000;if(compact&&!getStyleClass().contains("compact-result"))getStyleClass().add("compact-result");if(!compact)getStyleClass().remove("compact-result");});
        FadeTransition fade=new FadeTransition(Duration.millis(480),heading);fade.setFromValue(.25);fade.setToValue(1);
        ScaleTransition scale=new ScaleTransition(Duration.millis(520),title);scale.setFromX(.94);scale.setFromY(.94);scale.setToX(1);scale.setToY(1);
        intro=new ParallelTransition(fade,scale);
        particles=new AnimationTimer(){@Override public void handle(long now){
            if(inFrame||closed)return;inFrame=true;
            try{double dt=clock.tick(now);if(scenes.isReducedMotion()){intro.stop();heading.setOpacity(1);title.setScaleX(1);title.setScaleY(1);}else time+=dt;paintEmblem();}finally{inFrame=false;}
        }};
        sceneProperty().addListener((p,old,scene)->{if(scene==null)close();else if(!closed){clock.reset();particles.start();if(!scenes.isReducedMotion())intro.play();scenes.playSoundEffect(result.outcome().name().toLowerCase());Platform.runLater(()->{if(!closed)play.requestFocus();});}});
        paintEmblem();
    }
    private GridPane scoreboard() {
        GridPane grid=new GridPane();grid.setHgap(10);grid.setVgap(6);grid.getStyleClass().add("result-scoreboard");
        for(double width:new double[]{7,28,19,8,19,19}){ColumnConstraints c=new ColumnConstraints();c.setPercentWidth(width);grid.getColumnConstraints().add(c);}
        String[] headers={"RANK","COMMANDER","CLASS","KOs","DAMAGE","ACCURACY"};
        for(int col=0;col<headers.length;col++)grid.add(label(headers[col],"result-column"),col,0);
        int row=1;
        for(var p:result.participants()) {
            String[] values={""+p.rank(),p.name()+(p.id()==result.localId()?" / YOU":""),p.type().name(),""+p.kills(),number(p.dealt()),p.accuracy()+"%"};
            for(int col=0;col<values.length;col++) {
                Label cell=label(values[col],"result-cell");cell.setWrapText(true);cell.setMinWidth(0);cell.setMaxWidth(Double.MAX_VALUE);
                if(p.id()==result.localId())cell.getStyleClass().add("result-local");
                if(col==1)cell.setStyle("-fx-text-fill: "+PlayerPalette.css(p.id()-1)+";");grid.add(cell,col,row);
            }row++;
        }return grid;
    }
    private void paintEmblem() {
        GraphicsContext g=emblem.getGraphicsContext2D();g.clearRect(0,0,130,94);
        Color accent=switch(result.outcome()){case VICTORY->Color.web("#e5c87d");case DEFEAT->Color.web("#d77e77");case DRAW->Color.web("#8db5d2");};
        g.setStroke(accent.deriveColor(0,1,1,.5));g.setLineWidth(2);g.strokeOval(25,8,78,78);
        if(result.outcome()==MatchResult.Outcome.DEFEAT) {
            g.save();g.translate(65,49);g.scale(.9,.9);TankArtwork.draw(g,result.local().type(),accent,0,0,-.25,.2,0,0,.15,0);g.restore();
        }else {
            g.setFill(accent);g.fillPolygon(new double[]{43,65,87,81,65,49},new double[]{30,19,30,60,74,60},6);
            g.setStroke(Color.web("#15282a"));g.setLineWidth(4);
            if(result.outcome()==MatchResult.Outcome.VICTORY){g.strokeLine(53,44,63,54);g.strokeLine(63,54,78,35);}
            else{g.strokeLine(51,40,79,40);g.strokeLine(51,53,79,53);}
        }
        int count=scenes.getGraphicsQuality()==GraphicsQuality.LOW?7:16;
        for(int n=0;n<count;n++) {
            double phase=(time*.16+n*.067)%1,x=8+(n*47%113),y=88-phase*85;
            g.setFill(accent.deriveColor(0,.6,1,(1-phase)*.4));
            if(result.outcome()==MatchResult.Outcome.DEFEAT){g.setGlobalAlpha(.10*(1-phase));g.setFill(Color.LIGHTGRAY);g.fillOval(x,y,12+phase*15,12+phase*15);g.setGlobalAlpha(1);}
            else g.fillRect(x,y,2+n%2,3);
        }
    }
    private static VBox summary(String name,String value){return new VBox(4,label(name,"result-eyebrow"),label(value,"result-overview-value"));}
    private static Button action(String text,String style,Runnable callback){Button button=new Button(text);button.getStyleClass().addAll("menu-button",style);button.setOnAction(e->callback.run());return button;}
    private static Label label(String text,String style){Label label=new Label(text);label.getStyleClass().add(style);return label;}
    private static String number(double value){return String.format(java.util.Locale.ROOT,"%.0f",value);}
    private static String formatTime(double value){long n=(long)value;return String.format("%02d:%02d",n/60,n%60);}
    boolean isClosed(){return closed;}
    @Override public void close(){if(closed)return;closed=true;particles.stop();intro.stop();}
}
