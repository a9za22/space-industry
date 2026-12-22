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
    private double totalWMech;
    private double totalQLossEnv;
    private double totalQRelief;
    private double totalQOpenExhaust;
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

    /**
     * Steam-cycle plant-wide heat step including mechanical work and steam-side
     * losses, while keeping the legacy {@link #recordSubstep} signature intact.
     */
    public void recordSteamSubstep(
            double dt,
            double storedRoomsAndBricksAndSteamU,
            double burnerHeat,
            double envHeatLoss,
            double ductHeatLoss,
            double processHeat,
            double wMech,
            double qLossEnv,
            double qRelief,
            double qOpenExhaust,
            double breachBurnHeat
    ) {
        if (!Double.isFinite(dt) || !(dt > 0.0)) {
            throw new IllegalArgumentException("dt must be finite and > 0, got " + dt);
        }
        requireFinite(storedRoomsAndBricksAndSteamU, "storedRoomsAndBricksAndSteamU");
        requireFinite(burnerHeat, "burnerHeat");
        requireFinite(envHeatLoss, "envHeatLoss");
        requireFinite(ductHeatLoss, "ductHeatLoss");
        requireFinite(processHeat, "processHeat");
        requireFinite(wMech, "wMech");
        requireFinite(qLossEnv, "qLossEnv");
        requireFinite(qRelief, "qRelief");
        requireFinite(qOpenExhaust, "qOpenExhaust");
        requireFinite(breachBurnHeat, "breachBurnHeat");
        double deltaE = storedRoomsAndBricksAndSteamU - currentStoredHeat;
        double rhs = burnerHeat - envHeatLoss - ductHeatLoss - processHeat - wMech
                - qLossEnv - qRelief - qOpenExhaust - breachBurnHeat;
        double residualPerSec = Math.abs(deltaE - rhs) / dt;
        if (residualPerSec > maxSubstepResidualPerSec) {
            maxSubstepResidualPerSec = residualPerSec;
        }
        currentStoredHeat = storedRoomsAndBricksAndSteamU;
        totalBurnerHeat += burnerHeat;
        totalEnvHeatLoss += envHeatLoss;
        totalDuctHeatLoss += ductHeatLoss;
        totalProcessHeat += processHeat;
        totalWMech += wMech;
        totalQLossEnv += qLossEnv;
        totalQRelief += qRelief;
        totalQOpenExhaust += qOpenExhaust;
        totalBreachHeat += breachBurnHeat;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite, got " + value);
        }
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
                - totalConstructionHeat - totalBreachHeat
                - totalWMech - totalQLossEnv - totalQRelief - totalQOpenExhaust;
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

    public double totalWMech() {
        return totalWMech;
    }

    public double totalQLossEnv() {
        return totalQLossEnv;
    }

    public double totalQRelief() {
        return totalQRelief;
    }

    public double totalQOpenExhaust() {
        return totalQOpenExhaust;
    }

    public double maxSubstepResidualPerSec() {
        return maxSubstepResidualPerSec;
    }

    public double maxDiscreteResidual() {
        return maxDiscreteResidual;
    }
}
