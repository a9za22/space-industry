package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver.ComponentInput;
import com.spaceindustry.core.steam.FireboxGrateState;
import com.spaceindustry.core.steam.FluidPortDirection;
import com.spaceindustry.core.steam.SolverStepResult;
import com.spaceindustry.core.steam.SolverStepResult.LoopStepMetrics;
import com.spaceindustry.core.steam.SteamBranchSpec;
import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamMassLedger;
import com.spaceindustry.core.steam.SteamParams;
import com.spaceindustry.core.steam.SteamTopologyReconciler;
import com.spaceindustry.core.steam.SteamTopologyReconciler.ChamberPartition;
import com.spaceindustry.core.steam.SteamTopologyReconciler.SplitResult;
import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T16FluidRaceAndSplitTest {
    private static final double TOL = 1e-12;

    @Test
    void twoPortsRacingLast1mBSucceedsOnceAndConservesMass() {
        SteamFluidPortController controller = new SteamFluidPortController();
        SteamLoopState loop = new SteamLoopState(
                "race-loop", 3L, 0L,
                1.0, 0.001, 0.2, 0.2, 100.0, 100.0, 4.0, 4.0, 0.0);
        double beforeMass = totalMass(loop);

        // Both ports simulate before either executes: both see the last 1 mB.
        assertEquals(1, controller.drain(loop, 3L, false, 1000, false));
        assertEquals(1, controller.drain(loop, 3L, false, 1000, false));
        assertEquals(0.001, loop.condensateMassKg(), 0.0, "SIMULATE must not mutate state");

        // Sequential EXECUTE: first wins the last 1 mB, second re-checks headroom and gets 0.
        int first = controller.drain(loop, 3L, false, 1000, true);
        int second = controller.drain(loop, 3L, false, 1000, true);
        assertEquals(1, first, "first racing drain must take the last 1 mB");
        assertEquals(0, second, "second racing drain must observe empty tank and take 0");
        assertEquals(0.0, loop.condensateMassKg(), 0.0, "M_cond must end at exactly zero");
        assertEquals(beforeMass - 0.001, totalMass(loop), TOL,
                "mass ledger must close after single 1 mB extraction");

        // Port direction contract.
        assertEquals(FluidPortDirection.EVAP_FILL_ONLY, FluidPortDirection.valueOf("EVAP_FILL_ONLY"));
        assertEquals(FluidPortDirection.COND_DRAIN_ONLY, FluidPortDirection.valueOf("COND_DRAIN_ONLY"));
        assertTrue(FluidPortDirection.EVAP_FILL_ONLY.allowsFill());
        assertTrue(!FluidPortDirection.EVAP_FILL_ONLY.allowsDrain());
        assertTrue(FluidPortDirection.COND_DRAIN_ONLY.allowsDrain());
        assertTrue(!FluidPortDirection.COND_DRAIN_ONLY.allowsFill());
        assertEquals(0, controller.drain(loop, 3L, false, 0, false),
                "zero maxDrainMb must return zero");
        assertEquals(0, controller.drain(loop, 3L, false, -5, true),
                "negative maxDrainMb must return zero");
        assertEquals(0, controller.fill(loop, 3L, false, 0, true),
                "zero fill request must return zero");
    }

    @Test
    void simulateThenFreezeBeforeExecuteReturnsZero() {
        SteamFluidPortController controller = new SteamFluidPortController();
        SteamLoopState loop = new SteamLoopState(
                "freeze-loop", 5L, 0L,
                0.0, 0.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);

        // SIMULATE is a pure read and returns 500 mB fill capacity.
        SteamLoopState before = loop.snapshot();
        assertEquals(500, controller.fill(loop, 5L, false, 500, false));
        assertLoopBitwiseEquals(before, loop);

        // Freeze before EXECUTE: EXECUTE returns 0 and leaves state untouched.
        assertEquals(0, controller.fill(loop, 5L, true, 500, true));
        assertLoopBitwiseEquals(before, loop);

        // Topology generation advances before EXECUTE: stale execute returns 0.
        loop.setGeneration(6L);
        SteamLoopState afterGen = loop.snapshot();
        assertEquals(0, controller.fill(loop, 5L, false, 500, true));
        assertLoopBitwiseEquals(afterGen, loop);

        // Same gate for drain: simulate 500 mB, then freeze/generation stale blocks execute.
        assertEquals(500, controller.drain(loop, 6L, false, 500, false));
        assertLoopBitwiseEquals(afterGen, loop);
        assertEquals(0, controller.drain(loop, 6L, true, 500, true));
        assertLoopBitwiseEquals(afterGen, loop);
        assertEquals(0, controller.drain(loop, 7L, false, 500, true));
        assertLoopBitwiseEquals(afterGen, loop);

        // Valid EXECUTE at current generation still works and only touches target tank.
        assertEquals(500, controller.fill(loop, 6L, false, 500, true));
        assertEquals(0.5, loop.waterMassKg(), TOL);
        assertEquals(0.5, loop.condensateMassKg(), 0.0);
        assertEquals(500, controller.drain(loop, 6L, false, 500, true));
        assertEquals(0.0, loop.condensateMassKg(), 0.0);
        assertEquals(6L, loop.generation(), "port transfer must not mutate topology generation");
    }

    @Test
    void fractionalKgRemainderPreservesExactMassAcross1000MicroTransfers() {
        SteamFluidPortController controller = new SteamFluidPortController();
        SteamLoopState loop = new SteamLoopState(
                "fraction-loop", 2L, 0L,
                2.0, 1.0005, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        double beforeMass = totalMass(loop);

        long totalDrainedMb = 0;
        for (int i = 0; i < 1000; i++) {
            int drained = controller.drain(loop, 2L, false, 1, true);
            assertEquals(1, drained, "1 mB micro-drain #" + i + " must succeed");
            totalDrainedMb += drained;
        }
        double remainingKg = loop.condensateMassKg();
        assertEquals(1000L, totalDrainedMb);
        assertEquals(0.0005, remainingKg, 1e-9, "fractional sub-mB remainder must stay in tank");
        assertEquals(1.0005, totalDrainedMb * 0.001 + remainingKg, TOL,
                "totalDrainedMb * 0.001 + remainingKg must close to 1.0005 within 1e-12");
        assertEquals(beforeMass - 1.0, totalMass(loop), TOL,
                "loop mass must decrease by exactly 1.0 kg after 1000 mB drained");

        // Sub-mB remainder cannot be drained (no rounding-up dupe) and is not lost.
        assertEquals(0, controller.drain(loop, 2L, false, 1, true));
        assertEquals(remainingKg, loop.condensateMassKg(), 0.0,
                "failed drain must leave fractional remainder untouched");

        // Snapshot/restore preserves the fractional remainder.
        SteamLoopState snap = loop.snapshot();
        loop.setCondensateMassKg(7.0);
        loop.restoreFrom(snap);
        assertEquals(remainingKg, loop.condensateMassKg(), 0.0);

        // Symmetric fractional remainder on the fill (evaporator) side.
        SteamLoopState fillLoop = new SteamLoopState(
                "fill-fraction", 4L, 0L,
                0.0005, 0.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        long totalFilledMb = 0;
        for (int i = 0; i < 1000; i++) {
            int filled = controller.fill(fillLoop, 4L, false, 1, true);
            assertEquals(1, filled, "1 mB micro-fill #" + i + " must succeed");
            totalFilledMb += filled;
        }
        assertEquals(1000L, totalFilledMb);
        assertEquals(1.0005, totalFilledMb * 0.001 + 0.0005, TOL);
        assertEquals(1.0005, fillLoop.waterMassKg(), TOL,
                "fractional kg remainder must be preserved across 1000 fill micro-transfers");
    }

    @Test
    void exactOneKgDrainsAll1000mBWithoutStrandingOrDupe() {
        SteamFluidPortController controller = new SteamFluidPortController();
        SteamLoopState loop = new SteamLoopState(
                "exact-one-kg", 11L, 0L,
                0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);

        long totalDrainedMb = 0;
        for (int i = 0; i < 1000; i++) {
            int drained = controller.drain(loop, 11L, false, 1, true);
            assertEquals(1, drained, "1 mB drain #" + i + " from exact 1.0 kg must succeed");
            totalDrainedMb += drained;
        }
        assertEquals(1000L, totalDrainedMb);
        assertEquals(0.0, loop.condensateMassKg(), 0.0,
                "exact 1.0 kg drained in 1000 x 1 mB steps must end at exactly 0.0 kg");
        assertEquals(0, controller.drain(loop, 11L, false, 1, true),
                "1001st 1 mB drain must return 0 after tank is empty");
        assertEquals(0.0, loop.condensateMassKg(), 0.0);

        // Genuine sub-mB remainders must never round up into a dupe.
        SteamLoopState subMb = new SteamLoopState(
                "sub-mb", 12L, 0L,
                0.0, 0.0009999999999999999, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        assertEquals(0, controller.drain(subMb, 12L, false, 1, true),
                "0.0009999999999999999 kg is below 1 mB and must not round up into a dupe");
        assertEquals(0.0009999999999999999, subMb.condensateMassKg(), 0.0);

        SteamLoopState justUnder3mB = new SteamLoopState(
                "just-under-3mb", 13L, 0L,
                0.0, 0.0029999999999999996, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        assertEquals(2, controller.drain(justUnder3mB, 13L, false, 10, true),
                "0.0029999999999999996 kg holds exactly 2 whole mB, never 3");
        assertEquals(0.0009999999999999996, justUnder3mB.condensateMassKg(), 1e-18);

        // 1.0005 kg drained 1000 x 1 mB must leave exactly the 0.0005 kg sub-mB remainder.
        SteamLoopState fractional = new SteamLoopState(
                "fractional-exact", 14L, 0L,
                0.0, 1.0005, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        for (int i = 0; i < 1000; i++) {
            assertEquals(1, controller.drain(fractional, 14L, false, 1, true),
                    "1 mB drain #" + i + " from 1.0005 kg must succeed");
        }
        assertEquals(0.0005, fractional.condensateMassKg(), 1e-12,
                "1.0005 kg after 1000 x 1 mB drains must leave the 0.0005 kg remainder");

        // Symmetric exact fill: 0.0005 kg + 1000 x 1 mB must equal exactly 1.0005 kg.
        SteamLoopState fillLoop = new SteamLoopState(
                "fill-exact", 15L, 0L,
                0.0005, 0.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        for (int i = 0; i < 1000; i++) {
            assertEquals(1, controller.fill(fillLoop, 15L, false, 1, true),
                    "1 mB fill #" + i + " must succeed");
        }
        assertEquals(1.0005, fillLoop.waterMassKg(), 1e-12,
                "0.0005 kg plus 1000 x 1 mB must equal 1.0005 kg");
    }

    @Test
    void midBurnFireboxBreakDoesNotRefundIgnitedFuel() {
        SimParams params = SimParams.defaults();
        FireboxGrateState grate = new FireboxGrateState(params);
        assertEquals(2, grate.loadCoal(2));
        assertEquals(2, grate.coalSlotCount(), "both loaded coal items sit in unignited slot");
        assertEquals(FuelType.NONE, grate.activeFuel());
        assertEquals(0.0, grate.remainingFuelSeconds(), 0.0);

        // First tick ignites exactly one coal item and leaves the other in the slot.
        BurnerState.BurnStep step = grate.tick(0.25, 120.0, false, false, 0.0);
        assertTrue(step.heatEmitted() > 0.0, "ignited coal must emit heat");
        assertEquals(FuelType.COAL, grate.activeFuel(), "coal must be burning");
        assertTrue(grate.remainingFuelSeconds() > 0.0, "lit coal must have remaining burn time");
        assertEquals(1, grate.coalSlotCount(), "ignition must deduct exactly 1 fuel item once");

        // Further ticks keep burning the same lit item; slot count must not drop again.
        for (int i = 0; i < 40; i++) {
            grate.tick(0.25, 120.0, false, false, (i + 1) * 0.25);
        }
        assertEquals(1, grate.coalSlotCount(), "same lit item must not be deducted twice");
        assertTrue(grate.remainingFuelSeconds() > 0.0, "lit coal still mid-burn");

        FireboxGrateState.RemovedFuel removed = grate.onRemoved();
        assertEquals(1, removed.coal(), "only unignited slot coal drops on break");
        assertEquals(0, removed.briquette());
        assertEquals(1, removed.total());
        assertNotEquals(2, removed.coal(), "lit coal must never be refunded mid-burn");
        assertEquals(0, grate.coalSlotCount(), "slot must be cleared after removal");
        assertEquals(0, grate.onRemoved().total(), "onRemoved must be one-shot without dupes");
        assertEquals(0.0, grate.tick(0.25, 120.0, false, false, 11.0).heatEmitted(), 0.0,
                "removed grate must no longer burn");
        assertEquals(0, grate.loadCoal(1), "removed grate must not accept new fuel");
    }

    @Test
    void splitMergeAnd100WallEditsPreservePhaseAndVolumeConservation() {
        SteamTopologyReconciler reconciler = new SteamTopologyReconciler();
        SteamLoopState original = new SteamLoopState(
                "loop-main", 7L, 3L,
                12.5, 3.25, 1.5, 0.9, 750.0, 270.0, 8.0, 4.0, 0.25);

        List<ChamberPartition> partitions = List.of(
                partition("part-a", 8L, 4.0, 2.5,
                        new VoxelPos(0, 0, 0), new VoxelPos(1, 0, 0)),
                partition("part-b", 8L, 3.0, 1.0,
                        new VoxelPos(4, 1, 0), new VoxelPos(5, 1, 0)),
                partition("part-c", 8L, 1.0, 0.5,
                        new VoxelPos(9, 2, 0), new VoxelPos(10, 2, 0)));

        SplitResult split = reconciler.split(original, partitions);
        assertEquals(3, split.parts().size());
        assertSplitCloses(original, split);
        assertEquals(0.0, split.mOpenExhaust(), 1e-12, "full partition coverage vents no steam");
        assertEquals(0.0, split.qBreach(), 1e-12, "full partition coverage has no breach heat");

        SteamLoopState partA = split.parts().get(0);
        SteamLoopState partB = split.parts().get(1);
        SteamLoopState partC = split.parts().get(2);
        assertEquals("part-a", partA.loopId());
        assertEquals(8L, partA.generation());
        assertEquals(4.0, partA.highChamberVolume(), 0.0);
        assertEquals(2.5, partA.lowChamberVolume(), 0.0);
        assertEquals(3.0, partB.highChamberVolume(), 0.0);
        assertEquals(1.0, partC.highChamberVolume(), 0.0);

        // Unequal V_chamber partitions: liquid phases by total volume share,
        // steam phases by their own high/low volume share.
        double totalVolume = 12.0;
        double shareA = 6.5 / totalVolume;
        double shareB = 4.0 / totalVolume;
        double shareC = 1.5 / totalVolume;
        assertEquals(original.waterMassKg() * shareA, partA.waterMassKg(), 1e-9);
        assertEquals(original.waterMassKg() * shareB, partB.waterMassKg(), 1e-9);
        assertEquals(original.waterMassKg() * shareC, partC.waterMassKg(), 1e-9);
        assertEquals(original.condensateMassKg() * shareA, partA.condensateMassKg(), 1e-9);
        assertEquals(original.highSteamMassKg() * (4.0 / 8.0), partA.highSteamMassKg(), 1e-9);
        assertEquals(original.highSteamMassKg() * (3.0 / 8.0), partB.highSteamMassKg(), 1e-9);
        assertEquals(original.highSteamMassKg() * (1.0 / 8.0), partC.highSteamMassKg(), 1e-9);
        assertEquals(original.lowSteamMassKg() * (2.5 / 4.0), partA.lowSteamMassKg(), 1e-9);
        assertEquals(original.lowSteamMassKg() * (1.0 / 4.0), partB.lowSteamMassKg(), 1e-9);
        assertEquals(original.lowSteamMassKg() * (0.5 / 4.0), partC.lowSteamMassKg(), 1e-9);
        assertEquals(original.highSteamInternalU() * (4.0 / 8.0), partA.highSteamInternalU(), 1e-9);
        assertEquals(original.lowSteamInternalU() * (1.0 / 4.0), partB.lowSteamInternalU(), 1e-9);
        // Old pendingReturn is liquid and splits proportionally by total chamber volume;
        // its rounding remainder lands on the lowest VoxelPos partition (part-a).
        assertEquals(original.pendingReturnKg(), split.pendingReturnKg(), 1e-12);
        assertEquals(original.pendingReturnKg() * shareA, partA.pendingReturnKg(), 1e-9);
        assertEquals(original.pendingReturnKg() * shareB, partB.pendingReturnKg(), 1e-9);
        assertEquals(original.pendingReturnKg() * shareC, partC.pendingReturnKg(), 1e-9);

        // Merge back restores every phase and enthalpy, with new identity and volumes.
        SteamLoopState merged = reconciler.merge("loop-merged", 9L, split.parts(), 8.0, 4.0);
        assertEquals("loop-merged", merged.loopId());
        assertEquals(9L, merged.generation());
        assertEquals(8.0, merged.highChamberVolume(), 0.0);
        assertEquals(4.0, merged.lowChamberVolume(), 0.0);
        assertEquals(original.waterMassKg(), merged.waterMassKg(), 1e-9);
        assertEquals(original.condensateMassKg(), merged.condensateMassKg(), 1e-9);
        assertEquals(original.highSteamMassKg(), merged.highSteamMassKg(), 1e-9);
        assertEquals(original.lowSteamMassKg(), merged.lowSteamMassKg(), 1e-9);
        assertEquals(original.highSteamInternalU(), merged.highSteamInternalU(), 1e-9);
        assertEquals(original.lowSteamInternalU(), merged.lowSteamInternalU(), 1e-9);
        assertEquals(original.pendingReturnKg(), merged.pendingReturnKg(), 1e-9);
        assertTrue(Double.isFinite(merged.gaugePressureHighKpa(SteamParams.defaults())));
        assertTrue(Double.isFinite(merged.gaugePressureLowKpa(SteamParams.defaults())));

        // Merging zero parts with zero volumes yields a valid empty loop state.
        SteamLoopState emptyMerged = reconciler.merge("empty-merged", 1L, List.of(), 0.0, 0.0);
        assertEquals("empty-merged", emptyMerged.loopId());
        assertEquals(0.0, emptyMerged.highChamberVolume(), 0.0);
        assertEquals(0.0, emptyMerged.lowChamberVolume(), 0.0);
        assertEquals(0.0, totalMass(emptyMerged), 0.0);

        // Breach split: partitions cover only part of old volumes. Orphaned liquid

        // Breach split: partitions cover only part of old volumes. Orphaned liquid
        // routes to pendingReturnKg; orphaned steam is logged as mOpenExhaust/qBreach.
        List<ChamberPartition> breachedPartitions = List.of(
                partition("breach-a", 10L, 3.0, 1.5,
                        new VoxelPos(0, 0, 0), new VoxelPos(1, 0, 0)),
                partition("breach-b", 10L, 2.0, 0.5,
                        new VoxelPos(6, 0, 0), new VoxelPos(7, 0, 0)));
        SplitResult breach = reconciler.split(original, breachedPartitions);
        assertSplitCloses(original, breach);
        assertEquals(2, breach.parts().size());
        assertTrue(breach.pendingReturnKg() > original.pendingReturnKg(),
                "orphaned liquid volume share must route to pendingReturnKg");
        assertTrue(breach.mOpenExhaust() > 0.0,
                "orphaned steam volume share must be logged as open exhaust mass");
        assertTrue(breach.qBreach() > 0.0,
                "orphaned steam volume share must be logged as breach enthalpy");
        // Pre-existing pendingReturn is carried fully across surviving parts normalized
        // by their total volume (4.5 + 2.5 = 7.0); orphaned liquid share is added to the
        // lowest VoxelPos part (breach-a).
        double carriedPendingA = original.pendingReturnKg() * (4.5 / 7.0);
        double carriedPendingB = original.pendingReturnKg() * (2.5 / 7.0);
        double orphanLiquidKg = (original.waterMassKg() + original.condensateMassKg()) * (1.0 - 7.0 / 12.0);
        assertEquals(carriedPendingA + orphanLiquidKg,
                breach.parts().get(0).pendingReturnKg(), 1e-9);
        assertEquals(carriedPendingB, breach.parts().get(1).pendingReturnKg(), 1e-9);
        assertEquals(carriedPendingA + carriedPendingB + orphanLiquidKg,
                breach.pendingReturnKg(), 1e-9);

        // Zero partitions: all liquid (including old pending) returns to pendingReturnKg,
        // all steam becomes exhaust/breach.
        SplitResult fullyOrphaned = reconciler.split(original, List.of());
        assertSplitCloses(original, fullyOrphaned);
        assertTrue(fullyOrphaned.parts().isEmpty());
        assertEquals(original.waterMassKg() + original.condensateMassKg() + original.pendingReturnKg(),
                fullyOrphaned.pendingReturnKg(), 1e-9);
        assertEquals(original.highSteamMassKg() + original.lowSteamMassKg(),
                fullyOrphaned.mOpenExhaust(), 1e-9);
        assertEquals(original.highSteamInternalU() + original.lowSteamInternalU(),
                fullyOrphaned.qBreach(), 1e-9);

        // 100 deterministic random split/merge/breach wall edits.
        Random rng = new Random(20261222L);
        SteamLoopState current = original;
        double initialMass = totalMassIncludingPending(current);
        double initialU = current.highSteamInternalU() + current.lowSteamInternalU();
        double ventedMassKg = 0.0;
        double ventedHeatU = 0.0;
        long generation = 100L;
        int breachesObserved = 0;

        for (int edit = 0; edit < 100; edit++) {
            int count = 1 + rng.nextInt(4);
            double coverage = (edit % 5 == 0) ? 0.55 + 0.30 * rng.nextDouble() : 1.0;
            double highVolTotal = current.highChamberVolume() * coverage;
            double lowVolTotal = current.lowChamberVolume() * coverage;
            double[] highWeights = new double[count];
            double[] lowWeights = new double[count];
            double highWeightSum = 0.0;
            double lowWeightSum = 0.0;
            for (int i = 0; i < count; i++) {
                highWeights[i] = 0.1 + rng.nextDouble();
                lowWeights[i] = 0.1 + rng.nextDouble();
                highWeightSum += highWeights[i];
                lowWeightSum += lowWeights[i];
            }
            List<ChamberPartition> editPartitions = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                String id = "edit-" + edit + "-" + i;
                double highVol = highVolTotal * highWeights[i] / highWeightSum;
                double lowVol = lowVolTotal * lowWeights[i] / lowWeightSum;
                Set<VoxelPos> cells = Set.of(
                        new VoxelPos(edit * 10 + i, 0, edit),
                        new VoxelPos(edit * 10 + i, 1, edit));
                editPartitions.add(new ChamberPartition(id, generation, highVol, lowVol, cells));
            }

            SplitResult editSplit = reconciler.split(current, editPartitions);
            assertSplitCloses(current, editSplit);
            assertEquals(count, editSplit.parts().size());
            for (int i = 0; i < count; i++) {
                SteamLoopState part = editSplit.parts().get(i);
                ChamberPartition spec = editPartitions.get(i);
                assertEquals(spec.loopId(), part.loopId());
                assertEquals(spec.generation(), part.generation());
                assertEquals(spec.highChamberVolume(), part.highChamberVolume(), 0.0);
                assertEquals(spec.lowChamberVolume(), part.lowChamberVolume(), 0.0);
                assertNoNegativeInventory(part, "edit " + edit + " part " + i);
            }
            assertNoNegativeLedger(editSplit);
            if (editSplit.mOpenExhaust() > 0.0) {
                breachesObserved++;
            }
            ventedMassKg += editSplit.mOpenExhaust();
            ventedHeatU += editSplit.qBreach();

            double mergedHighVol = 0.0;
            double mergedLowVol = 0.0;
            for (SteamLoopState part : editSplit.parts()) {
                mergedHighVol += part.highChamberVolume();
                mergedLowVol += part.lowChamberVolume();
            }
            generation++;
            SteamLoopState mergedState = reconciler.merge(
                    "loop-edit-" + edit, generation, editSplit.parts(), mergedHighVol, mergedLowVol);
            assertNoNegativeInventory(mergedState, "edit " + edit + " merged");
            assertEquals(mergedHighVol, mergedState.highChamberVolume(), 0.0);
            assertEquals(mergedLowVol, mergedState.lowChamberVolume(), 0.0);

            double massResidual = Math.abs(totalMassIncludingPending(mergedState) + ventedMassKg - initialMass);
            double heatResidual = Math.abs(
                    mergedState.highSteamInternalU() + mergedState.lowSteamInternalU()
                            + ventedHeatU - initialU);
            assertTrue(massResidual < 1e-9,
                    "edit " + edit + " total mass residual " + massResidual + " exceeds 1e-9");
            assertTrue(heatResidual < 1e-9,
                    "edit " + edit + " total enthalpy residual " + heatResidual + " exceeds 1e-9");
            current = mergedState;
            generation++;
        }
        assertTrue(breachesObserved > 0, "random wall edits must exercise at least one breach");
        assertTrue(ventedMassKg > 0.0, "breach edits must vent some steam mass");
        assertTrue(ventedHeatU > 0.0, "breach edits must log some breach enthalpy");
    }

    @Test
    void partialSplitPendingReturnClosesMassThroughSolverAndLedger() {
        SteamTopologyReconciler reconciler = new SteamTopologyReconciler();
        SteamLoopState original = new SteamLoopState(
                "loop-split-pending", 20L, 5L,
                12.0, 3.0, 2.0, 1.0, 1000.0, 400.0, 8.0, 4.0, 0.0);
        // One surviving partition covers only half the old chamber volume, so half
        // the liquid becomes pendingReturnKg and half the steam vents as exhaust.
        List<ChamberPartition> partitions = List.of(
                partition("loop-pending", 21L, 4.0, 2.0,
                        new VoxelPos(0, 0, 0), new VoxelPos(1, 0, 0)));

        SplitResult split = reconciler.split(original, partitions);
        assertSplitCloses(original, split);
        SteamLoopState part = split.parts().getFirst();
        assertTrue(part.pendingReturnKg() > 0.0, "partial split must create pendingReturnKg > 0");
        assertEquals(split.pendingReturnKg(), part.pendingReturnKg(), 0.0);
        assertTrue(split.mOpenExhaust() > 0.0, "partial split vents orphaned steam as open exhaust");

        // A ledger initialized with the full loop mass (including pending) records the
        // topology event and subsequent solver substeps without residual drift.
        SteamMassLedger ledger = new SteamMassLedger(totalMassIncludingPending(original));
        ledger.recordTopologyEvent(part.waterMassKg(), part.condensateMassKg(),
                part.highSteamMassKg(), part.lowSteamMassKg(), part.pendingReturnKg(),
                split.mOpenExhaust());
        assertTrue(ledger.maxSubstepResidual() < 1e-9,
                "topology event residual " + ledger.maxSubstepResidual());
        assertEquals(split.mOpenExhaust(), ledger.totalOpenExhaustKg(), 1e-9);
        assertEquals(part.pendingReturnKg(), ledger.currentPendingKg(), 1e-9);
        assertEquals(part.pendingReturnKg(), ledger.totalTopologyPendingAddedKg(), 1e-9);
        assertTrue(Math.abs(ledger.cumulativeResidual()) < 1e-9,
                "topology cumulative residual " + ledger.cumulativeResidual());

        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        double[] capacities = {20.0, 20.0};
        double[] stored = {20.0 * (150.0 - 20.0), 20.0 * (40.0 - 20.0)};
        double[] envG = {0.0, 0.0};
        double[] explicitHeat = {0.0, 0.0};
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("loop-pending", 0, 1, 0, 1.0, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> loops = new ArrayList<>(List.of(part));

        double dt = 0.25;
        for (int step = 0; step < 10; step++) {
            SolverStepResult r = solver.stepComponent(dt, new ComponentInput(
                    SimParams.defaults(), capacities, stored, envG, explicitHeat, List.of(), branches, loops));
            assertTrue(r.committed(), "step " + step + " must commit");
            LoopStepMetrics m = r.loopMetrics().get("loop-pending");
            SteamLoopState after = loops.getFirst();
            ledger.recordSubstep(dt, after.waterMassKg(), after.condensateMassKg(),
                    after.highSteamMassKg(), after.lowSteamMassKg(), after.pendingReturnKg(),
                    0.0, 0.0, m.dmRelief(), m.dmOpenExhaust());
            assertTrue(ledger.maxSubstepResidual() < 1e-9,
                    "substep " + step + " residual " + ledger.maxSubstepResidual());
            stored = r.roomStoredHeatAfter();
        }
        assertEquals(part.pendingReturnKg(), loops.getFirst().pendingReturnKg(), 0.0,
                "solver must carry pendingReturnKg untouched");
        assertTrue(ledger.maxSubstepResidual() < 1e-9,
                "max substep residual " + ledger.maxSubstepResidual());
        assertTrue(Math.abs(ledger.cumulativeResidual()) < 1e-9,
                "cumulative residual " + ledger.cumulativeResidual());
    }

    @Test
    void mergeRejectsDuplicatePartLoopIds() {
        SteamTopologyReconciler reconciler = new SteamTopologyReconciler();
        SteamLoopState first = new SteamLoopState(
                "duplicate-loop", 3L, 0L,
                1.0, 0.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        SteamLoopState second = new SteamLoopState(
                "duplicate-loop", 3L, 0L,
                1.0, 0.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);

        assertThrows(IllegalArgumentException.class,
                () -> reconciler.merge("merged", 9L, List.of(first, second), 8.0, 8.0),
                "duplicate part loopId must be rejected");
    }

    @Test
    void mergeRejectsMismatchedPartGenerationsAndKeepsCallerGeneration() {
        SteamTopologyReconciler reconciler = new SteamTopologyReconciler();
        SteamLoopState gen3 = new SteamLoopState(
                "part-gen3", 3L, 0L,
                1.0, 0.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        SteamLoopState gen4 = new SteamLoopState(
                "part-gen4", 4L, 0L,
                1.0, 0.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);

        assertThrows(IllegalArgumentException.class,
                () -> reconciler.merge("merged", 9L, List.of(gen3, gen4), 8.0, 8.0),
                "mismatched part generations must be rejected");

        SteamLoopState sibling = new SteamLoopState(
                "part-gen3-b", 3L, 0L,
                2.0, 1.5, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0, 0.0);
        SteamLoopState merged = reconciler.merge("merged", 9L, List.of(gen3, sibling), 8.0, 8.0);
        assertEquals(9L, merged.generation(), "merge must keep the caller-supplied newGeneration");
        assertEquals(3.0, merged.waterMassKg(), 1e-12);
        assertEquals(2.0, merged.condensateMassKg(), 1e-12);
    }

    private static ChamberPartition partition(String id, long generation, double highVol, double lowVol,
                                              VoxelPos... cells) {
        return new ChamberPartition(id, generation, highVol, lowVol, Set.of(cells));
    }

    private static void assertSplitCloses(SteamLoopState before, SplitResult result) {
        double beforeMass = totalMassIncludingPending(before);
        double beforeU = before.highSteamInternalU() + before.lowSteamInternalU();
        double partsMass = 0.0;
        double partsPending = 0.0;
        double partsU = 0.0;
        for (int i = 0; i < result.parts().size(); i++) {
            SteamLoopState part = result.parts().get(i);
            assertNoNegativeInventory(part, "split part " + i);
            partsMass += part.waterMassKg() + part.condensateMassKg()
                    + part.highSteamMassKg() + part.lowSteamMassKg();
            partsPending += part.pendingReturnKg();
            partsU += part.highSteamInternalU() + part.lowSteamInternalU();
        }
        assertNoNegativeLedger(result);
        if (!result.parts().isEmpty()) {
            assertEquals(partsPending, result.pendingReturnKg(), 1e-12,
                    "SplitResult.pendingReturnKg must equal sum of part pendingReturnKg");
        }
        double afterMass = partsMass + result.pendingReturnKg() + result.mOpenExhaust();
        assertEquals(beforeMass, afterMass, 1e-9,
                "oldTotal must equal sum(newParts) + pendingReturn + mOpenExhaust within 1e-9");
        assertEquals(beforeU, partsU + result.qBreach(), 1e-9,
                "old enthalpy must equal sum(newParts U) + qBreach within 1e-9");
    }

    private static void assertNoNegativeInventory(SteamLoopState s, String label) {
        assertTrue(s.waterMassKg() >= 0.0, label + " negative water mass: " + s.waterMassKg());
        assertTrue(s.condensateMassKg() >= 0.0, label + " negative condensate mass: " + s.condensateMassKg());
        assertTrue(s.highSteamMassKg() >= 0.0, label + " negative high steam mass: " + s.highSteamMassKg());
        assertTrue(s.lowSteamMassKg() >= 0.0, label + " negative low steam mass: " + s.lowSteamMassKg());
        assertTrue(s.highSteamInternalU() >= 0.0, label + " negative high U: " + s.highSteamInternalU());
        assertTrue(s.lowSteamInternalU() >= 0.0, label + " negative low U: " + s.lowSteamInternalU());
        assertTrue(s.pendingReturnKg() >= 0.0, label + " negative pendingReturnKg: " + s.pendingReturnKg());
        assertTrue(s.highChamberVolume() >= 0.0, label + " negative high volume");
        assertTrue(s.lowChamberVolume() >= 0.0, label + " negative low volume");
    }

    private static void assertNoNegativeLedger(SplitResult result) {
        assertTrue(result.pendingReturnKg() >= 0.0, "negative pendingReturnKg in SplitResult");
        assertTrue(result.mOpenExhaust() >= 0.0, "negative mOpenExhaust in SplitResult");
        assertTrue(result.qBreach() >= 0.0, "negative qBreach in SplitResult");
    }

    private static double totalMass(SteamLoopState s) {
        return s.waterMassKg() + s.condensateMassKg() + s.highSteamMassKg() + s.lowSteamMassKg();
    }

    private static double totalMassIncludingPending(SteamLoopState s) {
        return totalMass(s) + s.pendingReturnKg();
    }

    private static void assertLoopBitwiseEquals(SteamLoopState expected, SteamLoopState actual) {
        assertEquals(expected.loopId(), actual.loopId());
        assertEquals(expected.generation(), actual.generation());
        assertEquals(expected.lastCommitNonce(), actual.lastCommitNonce());
        assertEquals(Double.doubleToLongBits(expected.waterMassKg()), Double.doubleToLongBits(actual.waterMassKg()));
        assertEquals(Double.doubleToLongBits(expected.condensateMassKg()), Double.doubleToLongBits(actual.condensateMassKg()));
        assertEquals(Double.doubleToLongBits(expected.highSteamMassKg()), Double.doubleToLongBits(actual.highSteamMassKg()));
        assertEquals(Double.doubleToLongBits(expected.lowSteamMassKg()), Double.doubleToLongBits(actual.lowSteamMassKg()));
        assertEquals(Double.doubleToLongBits(expected.highSteamInternalU()), Double.doubleToLongBits(actual.highSteamInternalU()));
        assertEquals(Double.doubleToLongBits(expected.lowSteamInternalU()), Double.doubleToLongBits(actual.lowSteamInternalU()));
        assertEquals(Double.doubleToLongBits(expected.highChamberVolume()), Double.doubleToLongBits(actual.highChamberVolume()));
        assertEquals(Double.doubleToLongBits(expected.lowChamberVolume()), Double.doubleToLongBits(actual.lowChamberVolume()));
        assertEquals(Double.doubleToLongBits(expected.pendingReturnKg()), Double.doubleToLongBits(actual.pendingReturnKg()));
    }
}
