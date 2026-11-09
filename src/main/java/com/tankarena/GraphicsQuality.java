package com.tankarena;

enum GraphicsQuality {
    LOW(100,100),MEDIUM(280,220),HIGH(600,360);
    final int particles,tracks;
    GraphicsQuality(int particles,int tracks){this.particles=particles;this.tracks=tracks;}
}
