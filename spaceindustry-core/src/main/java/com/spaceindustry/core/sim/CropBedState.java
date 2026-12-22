package com.spaceindustry.core.sim;

import com.spaceindustry.core.config.SimParams;

public final class CropBedState {
    private final SimParams params;
    private boolean planted;
    private boolean seesSky;
    private double progress;
    private int wheatProduced;

    public CropBedState(SimParams params, boolean seesSky) {
        this.params = params;
        this.seesSky = seesSky;
    }

    public void plant() {
        this.planted = true;
    }

    public void setSeesSky(boolean seesSky) {
        this.seesSky = seesSky;
    }

    public boolean seesSky() {
        return seesSky;
    }

    public double lightMultiplier() {
        return seesSky ? 1.0 : params.cropDarkLightMultiplier();
    }

    public double progress() {
        return progress;
    }

    public boolean isMature() {
        return planted && progress >= 1.0 - 1e-12;
    }

    public int wheatProduced() {
        return wheatProduced;
    }

    public void setProgressForTest(double progress) {
        this.planted = true;
        this.progress = Math.max(0.0, Math.min(1.0, progress));
    }

    /**
     * Advances growth. When autoExtract is true and room has space, harvests on completion and carries over progress
     * (matching Demo v0.4 Appendix A baseline simulation). Otherwise stops at mature state (1.0).
     */
    public int tick(double dt, double roomTempC, boolean autoExtract) {
        if (!planted) {
            return 0;
        }
        double rate = params.cropCurve().sample(roomTempC) * lightMultiplier();
        if (rate <= 0.0) {
            return 0;
        }
        if (isMature() && !autoExtract) {
            return 0;
        }
        progress += dt * rate / params.cropBaseSeconds();
        if (progress >= 1.0) {
            if (autoExtract) {
                progress -= 1.0;
                wheatProduced++;
                return 1;
            } else {
                progress = 1.0;
            }
        }
        return 0;
    }

    public boolean harvestIfMature() {
        if (!isMature()) {
            return false;
        }
        progress = 0.0;
        wheatProduced++;
        return true;
    }
}
