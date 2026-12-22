package com.spaceindustry.core.sim;

import com.spaceindustry.core.config.SimParams;

/**
 * Burner core state with separate coal/briquette buffers, briquette priority,
 * smothering (>=150C pause, <140C resume), and breach-time fuel drain tracking.
 */
public final class BurnerState {
    private final SimParams params;
    private int coalBuffer;
    private int briquetteBuffer;
    private boolean unlimitedCoal;

    private FuelType activeFuel = FuelType.NONE;
    private double remainingFuelSeconds;
    private boolean smothered;

    private double coalBurnedSeconds;
    private double briquetteBurnedSeconds;
    private double flameoutSeconds;
    private double smotherSeconds;
    private double firstBriquetteBurnTime = Double.NaN;

    public record BurnStep(double heatEmitted, double breachHeat, double flameoutDelta, double smotherDelta) {
    }

    public record Snapshot(
            int coalBuffer,
            int briquetteBuffer,
            FuelType activeFuel,
            double remainingFuelSeconds,
            boolean smothered,
            double coalBurnedSeconds,
            double briquetteBurnedSeconds,
            double flameoutSeconds,
            double smotherSeconds,
            double firstBriquetteBurnTime
    ) {
    }

    public BurnerState(SimParams params) {
        this.params = params;
    }

    public void setUnlimitedCoal(boolean unlimitedCoal) {
        this.unlimitedCoal = unlimitedCoal;
    }

    public boolean isUnlimitedCoal() {
        return unlimitedCoal;
    }

    public int addCoal(int count) {
        if (count <= 0) {
            return 0;
        }
        int added = Math.min(count, params.bufferCapacity() - coalBuffer);
        coalBuffer += added;
        return added;
    }

    public void setCoalBuffer(int count) {
        this.coalBuffer = Math.max(0, count);
    }

    public int coalBuffer() {
        return coalBuffer;
    }

    public int removeAllCoal() {
        int removed = coalBuffer;
        coalBuffer = 0;
        unlimitedCoal = false;
        return removed;
    }

    public int addBriquette(int count) {
        if (count <= 0) {
            return 0;
        }
        int added = Math.min(count, params.bufferCapacity() - briquetteBuffer);
        briquetteBuffer += added;
        return added;
    }

    public void addBriquetteUnbounded(int count) {
        if (count > 0) {
            briquetteBuffer += count;
        }
    }

    public int briquetteBuffer() {
        return briquetteBuffer;
    }

    public void setBriquetteBuffer(int count) {
        briquetteBuffer = Math.max(0, count);
    }

    public FuelType activeFuel() {
        return activeFuel;
    }

    public double remainingFuelSeconds() {
        return remainingFuelSeconds;
    }

    public boolean isSmothered() {
        return smothered;
    }

    public double coalBurnedSeconds() {
        return coalBurnedSeconds;
    }

    public double briquetteBurnedSeconds() {
        return briquetteBurnedSeconds;
    }

    public double flameoutSeconds() {
        return flameoutSeconds;
    }

    public double smotherSeconds() {
        return smotherSeconds;
    }

    public boolean hasFirstBriquetteBurned() {
        return !Double.isNaN(firstBriquetteBurnTime);
    }

    public double firstBriquetteBurnTime() {
        return firstBriquetteBurnTime;
    }

    public BurnStep tick(double dt, double roomTempC, boolean breached, boolean frozen, double currentSimTime) {
        if (frozen) {
            return new BurnStep(0.0, 0.0, 0.0, 0.0);
        }

        if (!breached) {
            if (!smothered && roomTempC >= params.smotherTriggerTempC()) {
                smothered = true;
            } else if (smothered && roomTempC < params.smotherResumeTempC()) {
                smothered = false;
            }
        } else {
            smothered = false;
        }

        if (smothered) {
            smotherSeconds += dt;
            return new BurnStep(0.0, 0.0, 0.0, dt);
        }

        double heat = 0.0;
        double flameoutDelta = 0.0;
        double rem = dt;
        double tCursor = currentSimTime;

        while (rem > 1e-12) {
            if (remainingFuelSeconds <= 1e-12) {
                if (breached) {
                    // Breached rooms do NOT ignite new fuel; remaining ignited fuel continues burning and venting.
                    activeFuel = FuelType.NONE;
                    remainingFuelSeconds = 0.0;
                    flameoutDelta += rem;
                    flameoutSeconds += rem;
                    break;
                }
                if (briquetteBuffer > 0) {
                    briquetteBuffer--;
                    remainingFuelSeconds = params.briquetteBurnSeconds();
                    activeFuel = FuelType.BRIQUETTE;
                    if (Double.isNaN(firstBriquetteBurnTime)) {
                        firstBriquetteBurnTime = tCursor;
                    }
                } else if (unlimitedCoal || coalBuffer > 0) {
                    if (!unlimitedCoal) {
                        coalBuffer--;
                    }
                    remainingFuelSeconds = params.coalBurnSeconds();
                    activeFuel = FuelType.COAL;
                } else {
                    activeFuel = FuelType.NONE;
                    remainingFuelSeconds = 0.0;
                    flameoutDelta += rem;
                    flameoutSeconds += rem;
                    break;
                }
            }

            double use = Math.min(rem, remainingFuelSeconds);
            remainingFuelSeconds -= use;
            rem -= use;
            tCursor += use;
            heat += params.burnerPowerU() * use;
            if (activeFuel == FuelType.BRIQUETTE) {
                briquetteBurnedSeconds += use;
            } else if (activeFuel == FuelType.COAL) {
                coalBurnedSeconds += use;
            }
            if (remainingFuelSeconds <= 1e-12) {
                remainingFuelSeconds = 0.0;
                activeFuel = FuelType.NONE;
            }
        }

        // Wait: preserve activeFuel for caller inspection right after tick when fuel just ignited and still has time left.
        // If fuel ran out cleanly at step end, activeFuel is NONE.
        double breachHeat = breached ? heat : 0.0;
        return new BurnStep(heat, breachHeat, flameoutDelta, 0.0);
    }

    public Snapshot snapshot() {
        return new Snapshot(coalBuffer, briquetteBuffer, activeFuel, remainingFuelSeconds, smothered,
                coalBurnedSeconds, briquetteBurnedSeconds, flameoutSeconds, smotherSeconds, firstBriquetteBurnTime);
    }

    /**
     * Resets every mutable field to fresh-burner defaults. Used by
     * {@code FireboxGrateState.onRemoved()} so retained references to this
     * burner never leak stale lit fuel, smothered state or burn statistics.
     */
    public void reset() {
        coalBuffer = 0;
        briquetteBuffer = 0;
        unlimitedCoal = false;
        activeFuel = FuelType.NONE;
        remainingFuelSeconds = 0.0;
        smothered = false;
        coalBurnedSeconds = 0.0;
        briquetteBurnedSeconds = 0.0;
        flameoutSeconds = 0.0;
        smotherSeconds = 0.0;
        firstBriquetteBurnTime = Double.NaN;
    }

    public static BurnerState fromSnapshot(SimParams params, Snapshot snap) {
        BurnerState b = new BurnerState(params);
        b.coalBuffer = snap.coalBuffer();
        b.briquetteBuffer = snap.briquetteBuffer();
        b.activeFuel = snap.activeFuel();
        b.remainingFuelSeconds = snap.remainingFuelSeconds();
        b.smothered = snap.smothered();
        b.coalBurnedSeconds = snap.coalBurnedSeconds();
        b.briquetteBurnedSeconds = snap.briquetteBurnedSeconds();
        b.flameoutSeconds = snap.flameoutSeconds();
        b.smotherSeconds = snap.smotherSeconds();
        b.firstBriquetteBurnTime = snap.firstBriquetteBurnTime();
        return b;
    }
}
