package com.spaceindustry.core.sim;

import com.spaceindustry.core.config.SimParams;

public final class DryerState {
    private final SimParams params;
    private int inputWheat;
    private int outputBriquettes;
    private boolean locked;
    private double progress;
    private int briquettesProduced;
    private boolean unlimitedOutput;

    public record DismantleResult(int wheatReturned, int briquettesReturned) {
    }

    public DryerState(SimParams params) {
        this.params = params;
    }

    public static DryerState resume(SimParams params, boolean locked, double progress) {
        DryerState dryer = new DryerState(params);
        dryer.locked = locked;
        dryer.progress = locked ? Math.clamp(progress, 0.0, 1.0) : 0.0;
        return dryer;
    }

    public void setUnlimitedOutput(boolean unlimitedOutput) {
        this.unlimitedOutput = unlimitedOutput;
    }

    public int addWheat(int count) {
        if (count <= 0) {
            return 0;
        }
        int added = Math.min(count, params.bufferCapacity() - inputWheat);
        inputWheat += added;
        return added;
    }

    public void addWheatUnbounded(int count) {
        if (count > 0) {
            inputWheat += count;
        }
    }

    public int inputWheat() {
        return inputWheat;
    }

    public int outputBriquettes() {
        return outputBriquettes;
    }

    public boolean isLocked() {
        return locked;
    }

    public double progress() {
        return progress;
    }

    public int briquettesProduced() {
        return briquettesProduced;
    }

    public int takeBriquettes(int maxCount) {
        int taken = Math.min(maxCount, outputBriquettes);
        outputBriquettes -= taken;
        return taken;
    }

    public double tick(double dt, double roomTempC, boolean frozenOrBreached) {
        return tick(dt, roomTempC, frozenOrBreached, null);
    }

    public double tick(double dt, double roomTempC, boolean frozenOrBreached, Runnable onBatchComplete) {
        if (frozenOrBreached) {
            return 0.0;
        }
        if (!locked) {
            boolean hasSpace = unlimitedOutput || (params.bufferCapacity() - outputBriquettes) >= params.dryerOutputPerBatch();
            if (inputWheat >= params.dryerInputPerBatch() && hasSpace) {
                inputWheat -= params.dryerInputPerBatch();
                locked = true;
                progress = 0.0;
            }
        }
        if (!locked) {
            return 0.0;
        }
        double rate = params.dryerCurve().sample(roomTempC);
        if (rate <= 0.0) {
            return 0.0;
        }
        double inc = dt * rate / params.dryerBaseSeconds();
        double frac = Math.min(1.0, (1.0 - progress) / inc);
        double heatConsumed = params.dryerPowerU() * rate * dt * frac;
        progress += inc * frac;
        if (progress >= 1.0 - 1e-9) {
            locked = false;
            progress = 0.0;
            briquettesProduced += params.dryerOutputPerBatch();
            if (onBatchComplete != null) {
                onBatchComplete.run();
            } else if (!unlimitedOutput) {
                outputBriquettes += params.dryerOutputPerBatch();
            }
        }
        return heatConsumed;
    }

    public DismantleResult dismantle() {
        int wheat = inputWheat + (locked ? params.dryerInputPerBatch() : 0);
        int bricks = outputBriquettes;
        inputWheat = 0;
        outputBriquettes = 0;
        locked = false;
        progress = 0.0;
        return new DismantleResult(wheat, bricks);
    }
}
