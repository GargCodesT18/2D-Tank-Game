package com.tankarena;

/** Simulation-only balance configuration, shared by humans and bots. Fractions use maximum HP. */
record RegenerationRules(double delaySeconds, double fractionPerSecond, double capFraction) {
    static final RegenerationRules DEFAULT = new RegenerationRules(6, .03, .70);
    RegenerationRules {
        if (!Double.isFinite(delaySeconds) || delaySeconds < 0
                || !Double.isFinite(fractionPerSecond) || fractionPerSecond <= 0 || fractionPerSecond > 1
                || !Double.isFinite(capFraction) || capFraction <= 0 || capFraction > 1)
            throw new IllegalArgumentException("Invalid regeneration rules");
    }
}
