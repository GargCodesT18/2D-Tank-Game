package com.tankarena;

/** The same input-independent clock used by the JavaFX screen and pause regression tests. */
final class SinglePlayerSession {
    private final GameWorld world;
    private boolean paused;
    private double elapsed;
    SinglePlayerSession(GameWorld world){this.world=world;}
    void advance(double seconds,GameWorld.PlayerInput input) {
        if(paused)return;
        world.update(seconds,input.up,input.down,input.left,input.right,input.aimX,input.aimY,input.fire);
        elapsed+=Math.min(seconds,.05);
    }
    void pause(){paused=true;} void resume(){paused=false;}
    void reset(){world.reset();elapsed=0;paused=false;}
    boolean paused(){return paused;} double elapsed(){return elapsed;}
}
