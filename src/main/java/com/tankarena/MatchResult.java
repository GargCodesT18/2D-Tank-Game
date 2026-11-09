package com.tankarena;

import java.util.*;
import java.util.function.IntFunction;

/** Immutable after-action data captured from completed simulation/snapshot state, without invented rewards. */
record MatchResult(Outcome outcome,String arena,String mode,double seconds,int localId,int winnerId,
                   List<Participant> participants) {
    enum Outcome { VICTORY, DEFEAT, DRAW }
    record Participant(int id,String name,TankType type,int kills,double dealt,double received,
                       int shots,int hits,int supplies,int walls,double health,double maximum,int rank) {
        int accuracy(){return shots==0?0:(int)Math.round(100.0*hits/shots);}
    }
    MatchResult { participants=List.copyOf(participants); }
    Participant local(){return participants.stream().filter(p->p.id==localId).findFirst().orElseThrow();}
    String winnerName(){return participants.stream().filter(p->p.id==winnerId).map(Participant::name).findFirst().orElse("No sole survivor");}
    static MatchResult solo(GameWorld world,DifficultyProfile difficulty,double seconds) {
        Outcome outcome=world.soloOutcome();if(outcome==null)throw new IllegalStateException("Solo match is still running");
        return capture(world,1,world.getWinnerPlayerId(),outcome,"SKIRMISH / "+difficulty.name(),seconds,
                id->id==1?"Commander":"AI "+(id-1));
    }
    static MatchResult multiplayer(GameWorld world,int localId,IntFunction<String> names) {
        if(!world.isNetworkGameOver())throw new IllegalStateException("Awaiting authoritative match outcome");
        int winner=world.getNetworkWinner();
        return capture(world,localId,winner,winner==0?Outcome.DRAW:winner==localId?Outcome.VICTORY:Outcome.DEFEAT,
                "FREE FOR ALL",world.getNetworkElapsed(),names);
    }
    private static MatchResult capture(GameWorld world,int localId,int winner,Outcome outcome,String mode,double seconds,IntFunction<String> names) {
        if(!world.isSlotActive(localId-1))throw new IllegalArgumentException("Local participant is absent");
        List<Participant> rows=new ArrayList<>();
        for(int slot=0;slot<world.getTankCount();slot++)if(world.isSlotActive(slot)) {
            Tank tank=world.getTank(slot);
            rows.add(new Participant(slot+1,names.apply(slot+1),tank.getType(),world.getKills(slot),world.getPlayerDamageDealt(slot),
                    world.getPlayerDamageReceived(slot),world.getPlayerShotsFired(slot),world.getPlayerShotsHit(slot),
                    world.getPlayerPowerUpsCollected(slot),world.getPlayerWallsDestroyed(slot),tank.getHealth(),tank.getMaxHealth(),0));
        }
        Comparator<Participant> order=Comparator.comparingInt((Participant p)->p.id==winner?0:1)
                .thenComparing(Comparator.comparingInt(Participant::kills).reversed())
                .thenComparing(Comparator.comparingDouble(Participant::dealt).reversed());
        rows.sort(order);List<Participant> ranked=new ArrayList<>();int rank=0;
        for(int i=0;i<rows.size();i++) {
            Participant p=rows.get(i);if(i==0||order.compare(rows.get(i-1),p)!=0)rank=i+1;
            ranked.add(new Participant(p.id,p.name,p.type,p.kills,p.dealt,p.received,p.shots,p.hits,p.supplies,p.walls,p.health,p.maximum,rank));
        }
        return new MatchResult(outcome,world.getArenaName(),mode,seconds,localId,winner,ranked);
    }
}
