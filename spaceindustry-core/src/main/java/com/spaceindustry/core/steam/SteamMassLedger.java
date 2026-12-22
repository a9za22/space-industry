package com.spaceindustry.core.steam;

/**
 * Steam/water mass conservation ledger.
 *
 * <p>Total loop mass includes the pending-return liquid bucket:
 * {@code totalMass = water + cond + high + low + pendingReturn}, and each
 * substep conserves
 * {@code Δ(water + cond + high + low + pendingReturn) = M_in - M_out - M_relief - M_open_exhaust}.</p>
 *
 * <p>Orphaned liquid from {@link SteamTopologyReconciler#split} moves
 * into {@code pendingReturnKg} via {@link #recordTopologyEvent}: zero mass is
 * lost because the liquid remains part of the loop's total mass. Orphaned
 * steam is logged through {@code mOpenExhaust} on that same event and on
 * subsequent substeps.</p>
 */
public final class SteamMassLedger {
    private final double initialTotalMassKg;
    private double currentTotalMassKg;
    private double currentPendingKg;
    private double totalTopologyPendingAddedKg;
    private double totalInKg;
    private double totalOutKg;
    private double totalReliefKg;
    private double totalOpenExhaustKg;
    private double maxSubstepResidual;

    public SteamMassLedger(double initialTotalMassKg) {
        this.initialTotalMassKg = initialTotalMassKg;
        this.currentTotalMassKg = initialTotalMassKg;
    }

    /**
     * Legacy four-phase overload. Delegates with the ledger's current
     * pending-return mass unchanged, so callers whose loops carry zero pending
     * return observe exact pre-existing behavior.
     */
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
        recordSubstep(dt, waterAfter, condAfter, highAfter, lowAfter,
                currentPendingKg, mIn, mOut, mRelief, mOpenExhaust);
    }

    /**
     * Records one coupled substep, including the pending-return bucket in total
     * loop mass: {@code water + cond + high + low + pendingReturn}.
     */
    public void recordSubstep(
            double dt,
            double waterAfter,
            double condAfter,
            double highAfter,
            double lowAfter,
            double pendingAfter,
            double mIn,
            double mOut,
            double mRelief,
            double mOpenExhaust
    ) {
        double totalAfter = waterAfter + condAfter + highAfter + lowAfter + pendingAfter;
        double deltaMass = totalAfter - currentTotalMassKg;
        double rhs = mIn - mOut - mRelief - mOpenExhaust;
        double residual = Math.abs(deltaMass - rhs);
        if (residual > maxSubstepResidual) {
            maxSubstepResidual = residual;
        }
        currentTotalMassKg = totalAfter;
        currentPendingKg = pendingAfter;
        totalInKg += mIn;
        totalOutKg += mOut;
        totalReliefKg += mRelief;
        totalOpenExhaustKg += mOpenExhaust;
    }

    /**
     * Records a topology settlement where orphaned liquid moves into
     * {@code pendingReturnKg} (zero mass lost) and orphaned steam is vented as
     * open exhaust. No external port acts during a topology event, so
     * {@code Δ(totalMass) = -mOpenExhaust}.
     */
    public void recordTopologyEvent(
            double waterAfter,
            double condAfter,
            double highAfter,
            double lowAfter,
            double pendingAfter,
            double mOpenExhaust
    ) {
        double totalAfter = waterAfter + condAfter + highAfter + lowAfter + pendingAfter;
        double deltaMass = totalAfter - currentTotalMassKg;
        double residual = Math.abs(deltaMass + mOpenExhaust);
        if (residual > maxSubstepResidual) {
            maxSubstepResidual = residual;
        }
        double pendingAdded = pendingAfter - currentPendingKg;
        if (pendingAdded > 0.0) {
            totalTopologyPendingAddedKg += pendingAdded;
        }
        currentTotalMassKg = totalAfter;
        currentPendingKg = pendingAfter;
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

    public double currentPendingKg() {
        return currentPendingKg;
    }

    public double totalTopologyPendingAddedKg() {
        return totalTopologyPendingAddedKg;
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
