package com.tankarena;

/** Session-local token bucket; simulation remains fixed-step regardless of command frequency. */
final class CommandRateLimiter {
    private final double rate, capacity;
    private double tokens;
    private long last=System.nanoTime();
    CommandRateLimiter(double rate,double capacity) { this.rate=rate;this.capacity=capacity;tokens=capacity; }
    boolean allow() { return allow(System.nanoTime()); }
    boolean allow(long now) {
        tokens=Math.min(capacity,tokens+Math.max(0,now-last)*rate/1_000_000_000.0);last=now;
        if(tokens<1)return false;
        tokens--;return true;
    }
}
