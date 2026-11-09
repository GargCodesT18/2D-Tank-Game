package com.tankarena;

/** A monotonic presentation clock; native resize/fullscreen events may deliver nested pulses. */
final class FrameClock {
    private long previous=Long.MIN_VALUE;
    double tick(long now) {
        if(previous==Long.MIN_VALUE){previous=now;return 0;}
        if(now<=previous)return 0;
        double seconds=Math.min(.05,(now-previous)/1e9);previous=now;return seconds;
    }
    void reset(){previous=Long.MIN_VALUE;}
}
