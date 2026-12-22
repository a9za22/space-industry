package com.spaceindustry.core.sim;

/**
 * Plant-wide energy conservation ledger (Demo v0.4 §6.2 & T01).
 */
public final class HeatLedger {
    private double initialStoredHeat;
    private double currentStoredHeat;
    private double totalBurnerHeat;
    private double totalEnvHeatLoss;
    private double totalDuctHeatLoss;
    private double totalProcessHeat;
    private double totalConstructionHeat;
    private double totalBreachHeat;
    private double maxSubstepResidualPerSec;
    private double maxDiscreteResidual;

    public HeatLedger(double initialStoredHeat) {
        this.initialStoredHeat = initialStoredHeat;
        this.currentStoredHeat = initialStoredHeat;
    }

    public void recordSubstep(
            double dt,
            double storedAfter,
            double burnerHeat,
            double envHeatLoss,
            double ductHeatLoss,
            double processHeat,
            double breachBurnHeat
    ) {
        double deltaE = storedAfter - currentStoredHeat;
        double rhs = burnerHeat - envHeatLoss - ductHeatLoss - processHeat - breachBurnHeat;
        double residualPerSec = Math.abs(deltaE - rhs) / dt;
        if (residualPerSec > maxSubstepResidualPerSec) {
            maxSubstepResidualPerSec = residualPerSec;
        }
        currentStoredHeat = storedAfter;
        totalBurnerHeat += burnerHeat;
        totalEnvHeatLoss += envHeatLoss;
        totalDuctHeatLoss += ductHeatLoss;
        totalProcessHeat += processHeat;
        totalBreachHeat += breachBurnHeat;
    }

    public void recordDiscreteEvent(double storedAfter, double constructionHeatRemoved, double breachHeatReleased) {
        double deltaE = storedAfter - currentStoredHeat;
        double rhs = -(constructionHeatRemoved + breachHeatReleased);
        double residual = Math.abs(deltaE - rhs);
        if (residual > maxDiscreteResidual) {
            maxDiscreteResidual = residual;
        }
        currentStoredHeat = storedAfter;
        totalConstructionHeat += constructionHeatRemoved;
        totalBreachHeat += breachHeatReleased;
    }

    public void resetBaseline(double storedHeat) {
        this.initialStoredHeat = storedHeat;
        this.currentStoredHeat = storedHeat;
    }

    public double cumulativeResidual() {
        double lhs = currentStoredHeat - initialStoredHeat;
        double rhs = totalBurnerHeat - totalEnvHeatLoss - totalDuctHeatLoss - totalProcessHeat
                - totalConstructionHeat - totalBreachHeat;
        return lhs - rhs;
    }

    public double currentStoredHeat() {
        return currentStoredHeat;
    }

    public double totalBurnerHeat() {
        return totalBurnerHeat;
    }

    public double totalEnvHeatLoss() {
        return totalEnvHeatLoss;
    }

    public double totalDuctHeatLoss() {
        return totalDuctHeatLoss;
    }

    public double totalProcessHeat() {
        return totalProcessHeat;
    }

    public double totalConstructionHeat() {
        return totalConstructionHeat;
    }

    public double totalBreachHeat() {
        return totalBreachHeat;
    }

    public double maxSubstepResidualPerSec() {
        return maxSubstepResidualPerSec;
    }

    public double maxDiscreteResidual() {
        return maxDiscreteResidual;
    }
}
