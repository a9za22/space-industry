package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.CropBedState;
import com.spaceindustry.core.sim.DryerState;
import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.sim.SmelterState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T03BatchAndInventoryTest {

    @Test
    void smelterDoesNotLockOrConsumeHeatWithSingleOreOrBlockedOutput() {
        SimParams params = SimParams.defaults();
        SmelterState smelter = new SmelterState(params, true);
        smelter.addOre(1);
        double heat = smelter.tick(0.25, 75.0, false);
        assertEquals(0.0, heat, 1e-9);
        assertEquals(1, smelter.inputOre());
        assertFalse(smelter.isLocked());

        // Fill output so 3 ingots cannot fit (64 - 62 = 2 free < 3)
        smelter.addOre(2);
        smelter.setOutputIngotsForTest(62);
        double heatBlocked = smelter.tick(0.25, 75.0, false);
        assertEquals(0.0, heatBlocked, 1e-9);
        assertEquals(3, smelter.inputOre());
        assertFalse(smelter.isLocked());
    }

    @Test
    void smelterDismantleReturnsLockedIngredientsAndOutputs() {
        SimParams params = SimParams.defaults();
        SmelterState smelter = new SmelterState(params, true);
        smelter.addOre(5);
        double heat = smelter.tick(0.25, 75.0, false);
        assertTrue(heat > 0.0);
        assertTrue(smelter.isLocked());
        assertEquals(3, smelter.inputOre());

        SmelterState.DismantleResult drops = smelter.dismantle();
        assertEquals(5, drops.rawOreReturned());
        assertEquals(0, drops.ingotsReturned());
        assertFalse(smelter.isLocked());
    }

    @Test
    void smelterSnapshotRoundTripPreservesProgressWithoutDuplicatingOutput() {
        SimParams params = SimParams.defaults();
        SmelterState original = new SmelterState(params, true);
        original.addOre(2);
        for (int i = 0; i < 79; i++) {
            original.tick(0.25, 75.0, false);
        }
        assertTrue(original.isLocked());
        assertEquals(0, original.outputIngots());

        SmelterState.Snapshot snap = original.snapshot();
        SmelterState restored = SmelterState.fromSnapshot(params, snap);
        double q = restored.tick(0.25, 75.0, false);
        assertTrue(q > 0.0);
        assertEquals(3, restored.outputIngots());
        assertFalse(restored.isLocked());
        assertEquals(0, restored.inputOre());

        // Extra tick with empty input emits nothing
        assertEquals(0.0, restored.tick(0.25, 75.0, false), 1e-9);
        assertEquals(3, restored.outputIngots());
    }

    @Test
    void dryerHoldsLockedBatchAtScorchZeroRateAndReturnsOnDismantle() {
        SimParams params = SimParams.defaults();
        DryerState dryer = new DryerState(params);
        dryer.addWheat(3);
        assertEquals(0.0, dryer.tick(0.25, 40.0, false), 1e-9);
        assertFalse(dryer.isLocked());

        dryer.addWheat(1);
        assertTrue(dryer.tick(0.25, 50.0, false) > 0.0);
        assertTrue(dryer.isLocked());
        double progressBefore = dryer.progress();

        // Scorch at 68C stops work with zero heat draw and retains locked wheat
        assertEquals(0.0, dryer.tick(0.25, 68.0, false), 1e-9);
        assertEquals(progressBefore, dryer.progress(), 1e-12);
        assertTrue(dryer.isLocked());

        DryerState.DismantleResult drops = dryer.dismantle();
        assertEquals(4, drops.wheatReturned());
        assertEquals(0, drops.briquettesReturned());
    }

    @Test
    void burnerPrioritizesBriquetteWithoutRefundingActiveCoal() {
        SimParams params = SimParams.defaults();
        BurnerState burner = new BurnerState(params);
        burner.addCoal(1);
        BurnerState.BurnStep s1 = burner.tick(0.25, 60.0, false, false, 0.0);
        assertEquals(FuelType.COAL, burner.activeFuel());
        assertEquals(135.0, s1.heatEmitted(), 1e-9);

        // Add briquette mid-coal burn: must NOT switch immediately
        burner.addBriquette(1);
        burner.tick(0.25, 60.0, false, false, 0.25);
        assertEquals(FuelType.COAL, burner.activeFuel());

        // Burn until end of coal (remaining 79.5s), then briquette ignites cleanly
        for (int i = 0; i < 318; i++) {
            burner.tick(0.25, 60.0, false, false, 0.5 + i * 0.25);
        }
        assertEquals(FuelType.NONE, burner.activeFuel());
        burner.tick(0.25, 60.0, false, false, 80.0);
        assertEquals(FuelType.BRIQUETTE, burner.activeFuel());
        assertEquals(80.0, burner.firstBriquetteBurnTime(), 1e-6);
    }

    @Test
    void cropBedHoldsAtMatureWhenBlockedUntilHarvested() {
        SimParams params = SimParams.defaults();
        CropBedState bed = new CropBedState(params, true);
        bed.plant();
        for (int i = 0; i < 250; i++) {
            bed.tick(0.25, 40.0, false);
        }
        assertTrue(bed.isMature());
        assertEquals(1.0, bed.progress(), 1e-9);
        assertTrue(bed.harvestIfMature());
        assertFalse(bed.isMature());
        assertEquals(0.0, bed.progress(), 1e-9);
    }
}
