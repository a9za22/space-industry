package com.spaceindustry.core.steam;

/**
 * Directional capability of one steam-loop fluid port.
 *
 * <p>Evaporator casings expose a fill-only port that injects external fluid-pipe
 * water into {@code M_water}; condenser banks expose a drain-only port that
 * extracts liquid condensate from {@code M_cond}. No hidden internal auto-return
 * path exists between the two tanks.</p>
 */
public enum FluidPortDirection {
    EVAP_FILL_ONLY(true, false),
    COND_DRAIN_ONLY(false, true);

    private final boolean fillAllowed;
    private final boolean drainAllowed;

    FluidPortDirection(boolean fillAllowed, boolean drainAllowed) {
        this.fillAllowed = fillAllowed;
        this.drainAllowed = drainAllowed;
    }

    public boolean allowsFill() {
        return fillAllowed;
    }

    public boolean allowsDrain() {
        return drainAllowed;
    }
}
