package com.tankarena;

/** Short, non-stacking combat modifiers. */
enum PowerUpType {
    SHIELD("SHIELD", 5.0),
    SPEED("SPEED BOOST", 5.0),
    REPAIR("REPAIR", 1.6),
    DAMAGE("DAMAGE BOOST", 5.0),
    RAPID_FIRE("RAPID FIRE", 5.0);

    private final String displayName;
    private final double duration;

    PowerUpType(String displayName, double duration) {
        this.displayName = displayName;
        this.duration = duration;
    }

    String getDisplayName() { return displayName; }
    double getDuration() { return duration; }
}
