package com.spaceindustry.core.steam;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Result of a coupled backward-Euler thermal-steam component step.
 *
 * <p>All extensive quantities ({@code qEvap}, {@code qCond}, {@code wMech}, ...)
 * are energy packets over the requested {@code dt} in thermal units {@code U};
 * mass packets are in {@code kg}. When the solver needed internal substeps,
 * extensive per-loop fields are summed over the original {@code dt},
 * {@code suOutput} is total mechanical work divided by the original {@code dt}
 * times {@code kSuPerU}, {@code rpmTarget} is the time-weighted average across
 * all accepted substeps, and {@code baseCapacity = SU_output / |rpmTarget|}
 * (zero at zero RPM).</p>
 */
public record SolverStepResult(
        boolean committed,
        int iterationsUsed,
        int subsplitsUsed,
        boolean solverFault,
        double[] roomStoredHeatAfter,
        double[] roomEndTempC,
        double[] envLoss,
        double[] ductLoss,
        double[] edgeHeatAtoB,
        Map<String, LoopStepMetrics> loopMetrics,
        double maxHeatResidualPerSec,
        double maxMassResidualKg
) {
    public SolverStepResult {
        roomStoredHeatAfter = (roomStoredHeatAfter != null) ? roomStoredHeatAfter.clone() : new double[0];
        roomEndTempC = (roomEndTempC != null) ? roomEndTempC.clone() : new double[0];
        envLoss = (envLoss != null) ? envLoss.clone() : new double[0];
        ductLoss = (ductLoss != null) ? ductLoss.clone() : new double[0];
        edgeHeatAtoB = (edgeHeatAtoB != null) ? edgeHeatAtoB.clone() : new double[0];
        loopMetrics = (loopMetrics != null)
                ? Collections.unmodifiableMap(new LinkedHashMap<>(loopMetrics))
                : Collections.emptyMap();
    }

    /**
     * Per-loop energy and mass packet breakdown for one step.
     */
    public record LoopStepMetrics(
            double qEvap,
            double qCond,
            double wMech,
            double qLossToRoom,
            double qLossEnv,
            double qRelief,
            double qOpenExhaust,
            double dmEvap,
            double dmWork,
            double dmCond,
            double dmRelief,
            double dmOpenExhaust,
            double suOutput,
            double rpmTarget,
            double baseCapacity
    ) {
    }
}
