package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.FactorySimulation;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T12SmotherAndMicroRoomTest {

    @Test
    void oneVoxelBurnerRoomSmothersAt150CAndResumesBelow140C() {
        SimParams params = SimParams.defaults();
        FactorySimulation micro = FactorySimulation.createSingleRoom(params, 1, 0.24, 0);
        micro.setCoal(1);

        // Step until smother triggers
        boolean triggered = false;
        double fuelAtTrigger = 0.0;
        for (int i = 0; i < 40; i++) {
            micro.step();
            if (micro.burner().isSmothered()) {
                triggered = true;
                fuelAtTrigger = micro.burner().remainingFuelSeconds();
                assertTrue(micro.smeltTempC() >= 150.0, "Smother must trigger at >=150C, got " + micro.smeltTempC());
                assertTrue(fuelAtTrigger > 75.0, "Remaining coal must be preserved");
                break;
            }
        }
        assertTrue(triggered, "1-voxel room must trigger smother");

        // While cooling down above 140C, fuel must remain paused
        boolean resumed = false;
        for (int i = 0; i < 40; i++) {
            double tempBefore = micro.smeltTempC();
            double fuelBefore = micro.burner().remainingFuelSeconds();
            micro.step();
            if (tempBefore >= 140.0) {
                assertTrue(micro.burner().isSmothered(), "Must stay smothered while >=140C (was " + tempBefore + ")");
                assertEquals(fuelBefore, micro.burner().remainingFuelSeconds(), 1e-12);
            } else {
                assertFalse(micro.burner().isSmothered(), "Must resume below 140C (was " + tempBefore + ")");
                assertTrue(micro.burner().remainingFuelSeconds() < fuelBefore, "Fuel must resume burning below 140C");
                resumed = true;
                break;
            }
        }
        assertTrue(resumed, "1-voxel room must cool below 140C and resume burning");
        assertTrue(micro.ledger().maxSubstepResidualPerSec() < 0.01);
    }

    @Test
    void twoVoxelRoomSmothersAndMicroConnectedToLargeRoomConservesWithFourSubsteps() {
        SimParams params = SimParams.defaults();
        FactorySimulation micro2 = FactorySimulation.createSingleRoom(params, 2, 0.40, 0);
        micro2.setCoal(1);
        boolean smothered2 = false;
        for (int i = 0; i < 40; i++) {
            micro2.step();
            if (micro2.burner().isSmothered()) {
                smothered2 = true;
                break;
            }
        }
        assertTrue(smothered2, "2-voxel room should smother at >=150C");
        assertTrue(micro2.ledger().maxSubstepResidualPerSec() < 0.01);

        // 1-voxel micro room linked to 100-voxel room stays stable at fixed 4 substeps/s and conserves heat
        ThermalNetworkSolver solver = new ThermalNetworkSolver(params);
        double[] cap = {1.2, 120.0};
        double[] stored = {0.0, 0.0};
        double[] envG = {0.20, 4.64};
        List<ThermalEdge> edges = List.of(new ThermalEdge.DirectGrille(0, 1, 0.5));
        double maxResidPerSec = 0.0;
        for (int i = 0; i < 400; i++) {
            ThermalNetworkSolver.StepResult res = solver.step(0.25, cap, stored, envG, new double[]{135.0, 0.0}, edges);
            double sumBefore = stored[0] + stored[1];
            double sumAfter = res.storedHeatAfter()[0] + res.storedHeatAfter()[1];
            double loss = res.envHeatLoss()[0] + res.envHeatLoss()[1];
            double residPerSec = Math.abs((sumAfter - sumBefore) - (135.0 - loss)) / 0.25;
            maxResidPerSec = Math.max(maxResidPerSec, residPerSec);
            stored = res.storedHeatAfter();
            assertTrue(Double.isFinite(res.endTempC()[0]) && Double.isFinite(res.endTempC()[1]));
            assertTrue(res.endTempC()[0] < 200.0 && res.endTempC()[1] > 20.0);
        }
        assertTrue(maxResidPerSec < 0.01, "Expected residual < 0.01 U/s, got " + maxResidPerSec);
    }

    @Test
    void closedGrilleNoOreSection7StaysBelow140AndNeverSmothers() {
        SimParams params = SimParams.defaults();
        FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, 0.0, true);
        sim.setUnlimitedCoal(true);
        sim.setUnlimitedOre(false);
        sim.setUnlimitedOutput(true);
        sim.runSeconds(900.0);

        assertEquals(136.38, sim.smeltTempC(), 0.2);
        assertFalse(sim.burner().isSmothered());
    }
}
