package com.spaceindustry.core.steam;

import java.util.Objects;

/**
 * Mutable aggregate state of one connected steam loop: water/condensate tanks,
 * high/low steam chambers and identity/commit metadata.
 */
public final class SteamLoopState {
    private final String loopId;
    private long generation;
    private long lastCommitNonce;
    private double waterMassKg;
    private double condensateMassKg;
    private double highSteamMassKg;
    private double lowSteamMassKg;
    private double highSteamInternalU;
    private double lowSteamInternalU;
    private double highChamberVolume;
    private double lowChamberVolume;
    private double pendingReturnKg;

    public SteamLoopState(
            String loopId,
            long generation,
            long lastCommitNonce,
            double waterMassKg,
            double condensateMassKg,
            double highSteamMassKg,
            double lowSteamMassKg,
            double highSteamInternalU,
            double lowSteamInternalU,
            double highChamberVolume,
            double lowChamberVolume,
            double pendingReturnKg
    ) {
        this.loopId = Objects.requireNonNull(loopId, "loopId");
        this.generation = generation;
        this.lastCommitNonce = lastCommitNonce;
        this.waterMassKg = waterMassKg;
        this.condensateMassKg = condensateMassKg;
        this.highSteamMassKg = highSteamMassKg;
        this.lowSteamMassKg = lowSteamMassKg;
        this.highSteamInternalU = highSteamInternalU;
        this.lowSteamInternalU = lowSteamInternalU;
        this.highChamberVolume = highChamberVolume;
        this.lowChamberVolume = lowChamberVolume;
        this.pendingReturnKg = pendingReturnKg;
    }

    public static SteamLoopState empty(
            String loopId,
            long generation,
            double highChamberVolume,
            double lowChamberVolume
    ) {
        return new SteamLoopState(
                loopId, generation, 0L,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                highChamberVolume, lowChamberVolume, 0.0);
    }

    /**
     * Closed-form gauge pressure recovered deterministically from persistent
     * {@code (mass, internalU, chamberVolume)}.
     */
    public static double computeGaugePressureKpa(
            SteamParams p,
            double massKg,
            double internalU,
            double chamberVolume
    ) {
        double vEff = Math.max(p.vMin(), chamberVolume);
        double h = (massKg > 0.0) ? (internalU / massKg) : 0.0;
        if (massKg > 0.0 && internalU > 0.0) {
            return clamp(p.kEos() * (massKg / vEff) * (h / p.latentHeatHfg()), 0.0, p.pMaxKpa());
        }
        return 0.0;
    }

    /**
     * Create {@code KineticBlockEntity} base capacity; zero RPM (or non-positive
     * RPM) reports zero to avoid division by zero and capacity amplification.
     */
    public static double computeBaseCapacity(double suOutput, double rpm) {
        return (rpm > 0.0) ? (suOutput / Math.abs(rpm)) : 0.0;
    }

    public double specificEnthalpyHigh() {
        return (highSteamMassKg > 0.0) ? (highSteamInternalU / highSteamMassKg) : 0.0;
    }

    public double specificEnthalpyLow() {
        return (lowSteamMassKg > 0.0) ? (lowSteamInternalU / lowSteamMassKg) : 0.0;
    }

    public double gaugePressureHighKpa(SteamParams p) {
        return computeGaugePressureKpa(p, highSteamMassKg, highSteamInternalU, highChamberVolume);
    }

    public double gaugePressureLowKpa(SteamParams p) {
        return computeGaugePressureKpa(p, lowSteamMassKg, lowSteamInternalU, lowChamberVolume);
    }

    public double tSatHighC(SteamParams p) {
        return p.saturationCurve().tSatFromGaugeKpa(gaugePressureHighKpa(p));
    }

    public double tCondSatLowC(SteamParams p) {
        return p.saturationCurve().tSatFromGaugeKpa(gaugePressureLowKpa(p));
    }

    /**
     * Defensive copy of every mutable field, suitable for zero-commit rollback.
     */
    public SteamLoopState snapshot() {
        return new SteamLoopState(
                loopId, generation, lastCommitNonce,
                waterMassKg, condensateMassKg, highSteamMassKg, lowSteamMassKg,
                highSteamInternalU, lowSteamInternalU,
                highChamberVolume, lowChamberVolume, pendingReturnKg);
    }

    /**
     * Restores every mutable field from a snapshot; the immutable {@code loopId}
     * identity is retained by this instance. A snapshot belonging to a different
     * loop is rejected before any field is mutated.
     */
    public void restoreFrom(SteamLoopState snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (!this.loopId.equals(snapshot.loopId)) {
            throw new IllegalArgumentException(
                    "Cannot restore snapshot for loop " + snapshot.loopId + " into loop " + loopId);
        }
        this.generation = snapshot.generation;
        this.lastCommitNonce = snapshot.lastCommitNonce;
        this.waterMassKg = snapshot.waterMassKg;
        this.condensateMassKg = snapshot.condensateMassKg;
        this.highSteamMassKg = snapshot.highSteamMassKg;
        this.lowSteamMassKg = snapshot.lowSteamMassKg;
        this.highSteamInternalU = snapshot.highSteamInternalU;
        this.lowSteamInternalU = snapshot.lowSteamInternalU;
        this.highChamberVolume = snapshot.highChamberVolume;
        this.lowChamberVolume = snapshot.lowChamberVolume;
        this.pendingReturnKg = snapshot.pendingReturnKg;
    }

    public String loopId() {
        return loopId;
    }

    public long generation() {
        return generation;
    }

    public void setGeneration(long generation) {
        this.generation = generation;
    }

    public long lastCommitNonce() {
        return lastCommitNonce;
    }

    public void setLastCommitNonce(long lastCommitNonce) {
        this.lastCommitNonce = lastCommitNonce;
    }

    public double waterMassKg() {
        return waterMassKg;
    }

    public void setWaterMassKg(double waterMassKg) {
        this.waterMassKg = waterMassKg;
    }

    public double condensateMassKg() {
        return condensateMassKg;
    }

    public void setCondensateMassKg(double condensateMassKg) {
        this.condensateMassKg = condensateMassKg;
    }

    public double highSteamMassKg() {
        return highSteamMassKg;
    }

    public void setHighSteamMassKg(double highSteamMassKg) {
        this.highSteamMassKg = highSteamMassKg;
    }

    public double lowSteamMassKg() {
        return lowSteamMassKg;
    }

    public void setLowSteamMassKg(double lowSteamMassKg) {
        this.lowSteamMassKg = lowSteamMassKg;
    }

    public double highSteamInternalU() {
        return highSteamInternalU;
    }

    public void setHighSteamInternalU(double highSteamInternalU) {
        this.highSteamInternalU = highSteamInternalU;
    }

    public double lowSteamInternalU() {
        return lowSteamInternalU;
    }

    public void setLowSteamInternalU(double lowSteamInternalU) {
        this.lowSteamInternalU = lowSteamInternalU;
    }

    public double highChamberVolume() {
        return highChamberVolume;
    }

    public void setHighChamberVolume(double highChamberVolume) {
        this.highChamberVolume = highChamberVolume;
    }

    public double lowChamberVolume() {
        return lowChamberVolume;
    }

    public void setLowChamberVolume(double lowChamberVolume) {
        this.lowChamberVolume = lowChamberVolume;
    }

    public double pendingReturnKg() {
        return pendingReturnKg;
    }

    public void setPendingReturnKg(double pendingReturnKg) {
        this.pendingReturnKg = pendingReturnKg;
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }
}
