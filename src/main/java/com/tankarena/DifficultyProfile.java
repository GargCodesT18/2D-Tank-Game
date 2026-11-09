package com.tankarena;

/** Difficulty changes perception and tactics; tank health, damage and weapon balance stay unchanged. */
enum DifficultyProfile {
    EASY("Cadet",0.60,10,0.65,0.55,2.5),
    NORMAL("Veteran",0.28,4,0.42,0.72,4),
    HARD("Ace",0.16,2,0.28,0.90,6);
    final String title;
    final double reaction,aimErrorDegrees,repathSeconds,strafeSpeed,memorySeconds;
    DifficultyProfile(String title,double reaction,double error,double repath,double strafe,double memory) {
        this.title=title;this.reaction=reaction;aimErrorDegrees=error;repathSeconds=repath;strafeSpeed=strafe;memorySeconds=memory;
    }
    @Override public String toString(){return name()+" / "+title;}
}
