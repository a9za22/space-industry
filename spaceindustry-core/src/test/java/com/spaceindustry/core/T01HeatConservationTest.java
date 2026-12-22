package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.FactorySimulation;
import com.spaceindustry.core.sim.HeatLedger;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class T01HeatConservationTest {

    @Test
    void doubleRoomThirtyMinutesConservesHeatEverySubstep() {
        SimParams params = SimParams.defaults();
        FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, 0.4, true);
        sim.setUnlimitedCoal(true);
        sim.setUnlimitedOre(true);
        sim.setUnlimitedOutput(true);

        sim.runSeconds(1800.0);

        HeatLedger ledger = sim.ledger();
        assertTrue(ledger.maxSubstepResidualPerSec() < 0.01,
                "Expected substep residual < 0.01 U/s, got " + ledger.maxSubstepResidualPerSec());
        assertTrue(Math.abs(ledger.cumulativeResidual()) < 0.01,
                "Expected cumulative residual < 0.01 U, got " + ledger.cumulativeResidual());
    }

    @Test
    void implicitNetworkSolverConservesEnergyAcrossAsymmetricRoomsAndDuct() {
        SimParams params = SimParams.defaults();
        ThermalNetworkSolver solver = new ThermalNetworkSolver(params);

        double[] cap = {120.0, 12.0, 240.0};
        double[] stored = {120.0 * 80.0, 12.0 * 10.0, 240.0 * 20.0};
        double[] envG = {4.64, 0.5, 8.64};
        double[] explicitHeat = {135.0, -30.0, -15.0};
        List<ThermalEdge> edges = List.of(
                new ThermalEdge.DirectGrille(0, 1, 0.5),
                new ThermalEdge.DuctLink(1, 2, 10, 0.8, 0.6, 0.50, true)
        );

        ThermalNetworkSolver.StepResult result = solver.step(0.25, cap, stored, envG, explicitHeat, edges);

        double deltaE = 0.0;
        double sumQ = 0.0;
        double sumEnv = 0.0;
        double sumDuct = 0.0;
        for (int i = 0; i < 3; i++) {
            deltaE += result.storedHeatAfter()[i] - stored[i];
            sumQ += explicitHeat[i];
            sumEnv += result.envHeatLoss()[i];
            sumDuct += result.ductHeatLoss()[i];
        }
        double residual = deltaE - (sumQ - sumEnv - sumDuct);
        assertTrue(Math.abs(residual) < 1e-8, "Expected near-zero residual, got " + residual);
    }
}
