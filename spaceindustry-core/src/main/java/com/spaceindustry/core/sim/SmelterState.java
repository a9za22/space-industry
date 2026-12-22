package com.spaceindustry.core.sim;

import com.spaceindustry.core.config.SimParams;

public final class SmelterState {
    private final SimParams params;
    private boolean clearanceOk;
    private int inputOre;
    private int outputIngots;
    private boolean locked;
    private double progress;
    private int batchesCompleted;
    private int ingotsProduced;
    private boolean unlimitedOre;
    private boolean unlimitedOutput;

    public record DismantleResult(int rawOreReturned, int ingotsReturned) {
    }

    public record Snapshot(
            boolean clearanceOk,
            int inputOre,
            int outputIngots,
            boolean locked,
            double progress,
            int batchesCompleted,
            int ingotsProduced
    ) {
    }

    public SmelterState(SimParams params, boolean clearanceOk) {
        this.params = params;
        this.clearanceOk = clearanceOk;
    }

    public void setClearanceOk(boolean clearanceOk) {
        this.clearanceOk = clearanceOk;
    }

    public boolean clearanceOk() {
        return clearanceOk;
    }

    public void setUnlimitedOre(boolean unlimitedOre) {
        this.unlimitedOre = unlimitedOre;
    }

    public void setUnlimitedOutput(boolean unlimitedOutput) {
        this.unlimitedOutput = unlimitedOutput;
    }

    public int addOre(int count) {
        if (count <= 0) {
            return 0;
        }
        int added = Math.min(count, params.bufferCapacity() - inputOre);
        inputOre += added;
        return added;
    }

    public void setOutputIngotsForTest(int count) {
        this.outputIngots = Math.max(0, Math.min(params.bufferCapacity(), count));
    }

    public int inputOre() {
        return inputOre;
    }

    public int outputIngots() {
        return outputIngots;
    }

    public boolean isLocked() {
        return locked;
    }

    public double progress() {
        return progress;
    }

    public int batchesCompleted() {
        return batchesCompleted;
    }

    public int ingotsProduced() {
        return ingotsProduced;
    }

    public int takeIngots(int maxCount) {
        int taken = Math.min(maxCount, outputIngots);
        outputIngots -= taken;
        return taken;
    }

    public double tick(double dt, double roomTempC, boolean frozenOrBreached) {
        if (frozenOrBreached || !clearanceOk) {
            return 0.0;
        }
        if (!locked) {
            boolean hasInput = unlimitedOre || inputOre >= params.smelterInputPerBatch();
            boolean hasSpace = unlimitedOutput || (params.bufferCapacity() - outputIngots) >= params.smelterOutputPerBatch();
            if (hasInput && hasSpace) {
                if (!unlimitedOre) {
                    inputOre -= params.smelterInputPerBatch();
                }
                locked = true;
                progress = 0.0;
            }
        }
        if (!locked) {
            return 0.0;
        }
        double rate = params.smelterCurve().sample(roomTempC);
        if (rate <= 0.0) {
            return 0.0;
        }
        double inc = dt * rate / params.smelterBaseSeconds();
        double frac = Math.min(1.0, (1.0 - progress) / inc);
        double heatConsumed = params.smelterPowerU() * rate * dt * frac;
        progress += inc * frac;
        if (progress >= 1.0 - 1e-9) {
            locked = false;
            progress = 0.0;
            batchesCompleted++;
            ingotsProduced += params.smelterOutputPerBatch();
            if (!unlimitedOutput) {
                outputIngots += params.smelterOutputPerBatch();
            }
        }
        return heatConsumed;
    }

    public DismantleResult dismantle() {
        int ore = inputOre + (locked ? params.smelterInputPerBatch() : 0);
        int ingots = outputIngots;
        inputOre = 0;
        outputIngots = 0;
        locked = false;
        progress = 0.0;
        return new DismantleResult(ore, ingots);
    }

    public Snapshot snapshot() {
        return new Snapshot(clearanceOk, inputOre, outputIngots, locked, progress, batchesCompleted, ingotsProduced);
    }

    public static SmelterState fromSnapshot(SimParams params, Snapshot snap) {
        SmelterState s = new SmelterState(params, snap.clearanceOk());
        s.inputOre = snap.inputOre();
        s.outputIngots = snap.outputIngots();
        s.locked = snap.locked();
        s.progress = snap.progress();
        s.batchesCompleted = snap.batchesCompleted();
        s.ingotsProduced = snap.ingotsProduced();
        return s;
    }
}
