package com.spaceindustry.core.steam;

/**
 * Steam/water mass conservation ledger:
 * {@code ΔM_water + ΔM_cond + ΔM_high + ΔM_low = M_in - M_out - M_relief - M_open_exhaust}.
 */
public final class SteamMassLedger {
    private final double initialTotalMassKg;
    private double currentTotalMassKg;
    private double totalInKg;
    private double totalOutKg;
    private double totalReliefKg;
    private double totalOpenExhaustKg;
    private double maxSubstepResidual;

    public SteamMassLedger(double initialTotalMassKg) {
        this.initialTotalMassKg = initialTotalMassKg;
        this.currentTotalMassKg = initialTotalMassKg;
    }

    public void recordSubstep(
            double dt,
            double waterAfter,
            double condAfter,
            double highAfter,
            double lowAfter,
            double mIn,
            double mOut,
            double mRelief,
            double mOpenExhaust
    ) {
        double totalAfter = waterAfter + condAfter + highAfter + lowAfter;
        double deltaMass = totalAfter - currentTotalMassKg;
        double rhs = mIn - mOut - mRelief - mOpenExhaust;
        double residual = Math.abs(deltaMass - rhs);
        if (residual > maxSubstepResidual) {
            maxSubstepResidual = residual;
        }
        currentTotalMassKg = totalAfter;
        totalInKg += mIn;
        totalOutKg += mOut;
        totalReliefKg += mRelief;
        totalOpenExhaustKg += mOpenExhaust;
    }

    public double cumulativeResidual() {
        double lhs = currentTotalMassKg - initialTotalMassKg;
        double rhs = totalInKg - totalOutKg - totalReliefKg - totalOpenExhaustKg;
        return lhs - rhs;
    }

    public double maxSubstepResidual() {
        return maxSubstepResidual;
    }

    public double currentTotalMassKg() {
        return currentTotalMassKg;
    }

    public double totalInKg() {
        return totalInKg;
    }

    public double totalOutKg() {
        return totalOutKg;
    }

    public double totalReliefKg() {
        return totalReliefKg;
    }

    public double totalOpenExhaustKg() {
        return totalOpenExhaustKg;
    }
}
