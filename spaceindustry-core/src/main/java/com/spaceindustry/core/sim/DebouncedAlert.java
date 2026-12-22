package com.spaceindustry.core.sim;

/**
 * Hysteresis + time debounce for player-facing alerts (Demo v0.4 §3: 3 s continuous hold to switch).
 * Production rates never read this state.
 */
public final class DebouncedAlert {
    private final double onThreshold;
    private final double offThreshold;
    private final boolean triggerWhenAbove;
    private final double debounceSeconds;

    private boolean active;
    private double pendingSeconds;

    public DebouncedAlert(double onThreshold, double offThreshold, boolean triggerWhenAbove, double debounceSeconds) {
        this.onThreshold = onThreshold;
        this.offThreshold = offThreshold;
        this.triggerWhenAbove = triggerWhenAbove;
        this.debounceSeconds = debounceSeconds;
    }

    public boolean update(double tempC, double dt) {
        boolean wantsChange;
        if (!active) {
            wantsChange = triggerWhenAbove ? tempC >= onThreshold : tempC <= onThreshold;
        } else {
            wantsChange = triggerWhenAbove ? tempC <= offThreshold : tempC >= offThreshold;
        }
        if (wantsChange) {
            pendingSeconds += dt;
            if (pendingSeconds + 1e-12 >= debounceSeconds) {
                active = !active;
                pendingSeconds = 0.0;
            }
        } else {
            pendingSeconds = 0.0;
        }
        return active;
    }

    public boolean isActive() {
        return active;
    }

    public double pendingSeconds() {
        return pendingSeconds;
    }
}
