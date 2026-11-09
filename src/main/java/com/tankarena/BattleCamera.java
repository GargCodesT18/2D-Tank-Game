package com.tankarena;

/** Uniform viewport transform shared by rendering, aiming and the minimap viewport. */
final class BattleCamera {
    private double x, y, scale = 1, viewWidth = 1000, viewHeight = 620, offsetX, offsetY;
    private boolean initialized;
    void update(double canvasWidth, double canvasHeight, double worldWidth, double worldHeight,
                double targetX, double targetY, double dt) {
        scale = Math.max(0.01, Math.min(canvasWidth/1000, canvasHeight/620));
        viewWidth = Math.min(1000,worldWidth);
        viewHeight = Math.min(620,worldHeight);
        offsetX=(canvasWidth-viewWidth*scale)/2;
        offsetY=(canvasHeight-viewHeight*scale)/2;
        double desiredX=clamp(targetX-viewWidth/2,0,worldWidth-viewWidth);
        double desiredY=clamp(targetY-viewHeight/2,0,worldHeight-viewHeight);
        double alpha=initialized ? 1-Math.exp(-10*Math.max(0,Math.min(dt,0.1))) : 1;
        x+= (desiredX-x)*alpha; y+=(desiredY-y)*alpha;
        x=clamp(x,0,worldWidth-viewWidth);y=clamp(y,0,worldHeight-viewHeight);
        initialized=true;
    }
    double worldX(double screenX) { return x+(screenX-offsetX)/scale; }
    double worldY(double screenY) { return y+(screenY-offsetY)/scale; }
    double screenX(double worldX) { return offsetX+(worldX-x)*scale; }
    double screenY(double worldY) { return offsetY+(worldY-y)*scale; }
    double getX(){return x;} double getY(){return y;} double getScale(){return scale;}
    double getViewWidth(){return viewWidth;} double getViewHeight(){return viewHeight;}
    double getOffsetX(){return offsetX;} double getOffsetY(){return offsetY;}
    private static double clamp(double value,double min,double max){return Math.max(min,Math.min(max,value));}
}
