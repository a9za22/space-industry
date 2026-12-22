package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.HeatLedger;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver.ComponentInput;
import com.spaceindustry.core.steam.ConductivePlateAccounting;
import com.spaceindustry.core.steam.SolverStepResult;
import com.spaceindustry.core.steam.SolverStepResult.LoopStepMetrics;
import com.spaceindustry.core.steam.SteamBranchSpec;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamMassLedger;
import com.spaceindustry.core.steam.SteamParams;
import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.core.thermal.ThermalEdge;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T14SteamConservationAndStabilityTest {
    private static final double AMBIENT = 20.0;
    private static final double DT = 0.25;

    @Test
    void singleVoxelDualCompetingSteamBranchesStayBounded() {
        ConductivePlateAccounting.PlateSplit interior = ConductivePlateAccounting.SHARED_INTERIOR_WALL.split(4.0);
        assertEquals(4.0, interior.interiorConductanceUPerC(), 0.0);
        assertEquals(0.0, interior.exteriorEnvConductanceUPerC(), 0.0);
        ConductivePlateAccounting.PlateSplit shell = ConductivePlateAccounting.EXTERIOR_SHELL.split(4.0);
        assertEquals(0.0, shell.interiorConductanceUPerC(), 0.0);
        assertEquals(4.0, shell.exteriorEnvConductanceUPerC(), 0.0);

        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SimParams params = SimParams.defaults();

        // Hot single voxel: C = 1.2 U/C, two competing evaporator branches
        // K = 4.0 each (kEvap 4.0 * plateArea 1.0), K_total = 8.0 > C/dt = 4.8,
        // so an explicit update would overshoot below T_sat.
        double[] capsHot = {1.2};
        double[] storedHot = storedFromTemps(capsHot, 110.0);
        double[] envHot = {0.0};
        double[] explicitHot = {0.0};
        List<SteamBranchSpec> hotBranches = List.of(
                new SteamBranchSpec("comp-hot-a", 0, -1, -1, 1.0, 0, false, 450.0, SteamWorkRegime.NORMAL),
                new SteamBranchSpec("comp-hot-b", 0, -1, -1, 1.0, 0, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> hotLoops = new ArrayList<>(List.of(
                loop("comp-hot-a", 10.0, 0.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0),
                loop("comp-hot-b", 10.0, 0.0, 0.0, 0.0, 0.0, 0.0, 4.0, 4.0)));
        List<SteamLoopState> hotBefore = snapshots(hotLoops);
        SolverStepResult rHot = solver.stepComponent(DT, new ComponentInput(params, capsHot, storedHot,
                envHot, explicitHot, List.of(), hotBranches, hotLoops));
        assertTrue(rHot.committed());
        assertFalse(rHot.solverFault());
        double tempHot = rHot.roomEndTempC()[0];
        assertTrue(tempHot >= 100.0, "hot voxel cooled past T_sat: " + tempHot);
        assertTrue(tempHot <= 110.0 + 1e-9, "hot voxel should not heat past its start: " + tempHot);
        assertTrue(tempHot >= 0.0, "negative temperature");
        assertTrue(plantHeatResidualPerSec(rHot, storedHot, explicitHot, hotBefore, hotLoops, DT) < 0.01);
        assertTrue(plantMassResidualKg(hotBefore, hotLoops, rHot) < 0.01);
        assertLoopResiduals(hotBefore, hotLoops, rHot, DT);

        // Cold single voxel: C = 1.2 U/C, two competing condenser branches
        // K = 3.0 each (kCond 1.5 * condenserPipes 2), K_total = 6.0 > C/dt = 4.8,
        // so an explicit update would overshoot above T_cond_sat. The bound below is
        // the pinned brief literal (100 C), stricter than the calibrated T_cond_sat.
        double[] capsCold = {1.2};
        double[] storedCold = storedFromTemps(capsCold, 40.0);
        double[] envCold = {0.0};
        double[] explicitCold = {0.0};
        List<SteamBranchSpec> coldBranches = List.of(
                new SteamBranchSpec("comp-cold-a", -1, 0, -1, 0.0, 2, false, 450.0, SteamWorkRegime.NORMAL),
                new SteamBranchSpec("comp-cold-b", -1, 0, -1, 0.0, 2, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> coldLoops = new ArrayList<>(List.of(
                loop("comp-cold-a", 0.0, 0.0, 0.0, 1.0, 0.0, 500.0, 4.0, 4.0),
                loop("comp-cold-b", 0.0, 0.0, 0.0, 1.0, 0.0, 500.0, 4.0, 4.0)));
        List<SteamLoopState> coldBefore = snapshots(coldLoops);
        SolverStepResult rCold = solver.stepComponent(DT, new ComponentInput(params, capsCold, storedCold,
                envCold, explicitCold, List.of(), coldBranches, coldLoops));
        assertTrue(rCold.committed());
        assertFalse(rCold.solverFault());
        double tempCold = rCold.roomEndTempC()[0];
        assertTrue(tempCold >= 40.0 - 1e-9, "cold voxel should not cool below its start: " + tempCold);
        assertTrue(tempCold <= 100.0, "cold voxel heated past T_cond_sat: " + tempCold);
        assertTrue(tempCold >= 0.0, "negative temperature");
        assertTrue(plantHeatResidualPerSec(rCold, storedCold, explicitCold, coldBefore, coldLoops, DT) < 0.01);
        assertTrue(plantMassResidualKg(coldBefore, coldLoops, rCold) < 0.01);
        assertLoopResiduals(coldBefore, coldLoops, rCold, DT);
    }

    @Test
    void hotAndColdMixedRoomConservesFirstLawAndEnthalpy() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams custom = customParams(5000.0, 8, 4);
        SimParams params = simWith(custom);

        // Room 0 mixes loop-a evaporator and loop-b condenser simultaneously.
        double[] capacities = {20.0, 20.0, 20.0};
        double[] stored = storedFromTemps(capacities, 135.0, 150.0, 35.0);
        double[] envG = {0.5, 0.5, 2.0};
        double[] explicitHeat = {12.0, 40.0, 0.0};
        List<ThermalEdge> edges = List.of(new ThermalEdge.DirectGrille(0, 1, 0.2));
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("mix-a", 0, 2, 0, 1.0, 1, false, 450.0, SteamWorkRegime.NORMAL),
                new SteamBranchSpec("mix-b", 1, 0, 1, 0.5, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> loops = new ArrayList<>(List.of(
                loop("mix-a", 50.0, 0.0, 1.0, 1.0, 500.0, 500.0, 4.0, 4.0),
                // loop-b low chamber starts hot enough that its condenser rejects heat into room 0 (135 C).
                loop("mix-b", 50.0, 0.0, 1.0, 6.0, 500.0, 3000.0, 4.0, 4.0)));

        HeatLedger heatLedger = new HeatLedger(sum(stored) + steamTotalU(loops));
        SteamMassLedger[] massLedgers = new SteamMassLedger[loops.size()];
        for (int i = 0; i < loops.size(); i++) {
            massLedgers[i] = new SteamMassLedger(loopMass(loops.get(i)));
        }

        for (int step = 0; step < 12; step++) {
            List<SteamLoopState> before = snapshots(loops);
            List<SteamLoopState> beforeForPlant = snapshots(loops);
            SolverStepResult r = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                    envG, explicitHeat, edges, branches, loops));
            assertTrue(r.committed(), "step " + step + " must commit");
            assertFalse(r.solverFault());
            assertTrue(plantHeatResidualPerSec(r, stored, explicitHeat, beforeForPlant, loops, DT) < 0.01);
            assertTrue(plantMassResidualKg(beforeForPlant, loops, r) < 0.01);
            assertLoopResiduals(beforeForPlant, loops, r, DT);
            LoopStepMetrics ma = r.loopMetrics().get("mix-a");
            LoopStepMetrics mb = r.loopMetrics().get("mix-b");
            assertTrue(ma.qEvap() > 0.0, "loop-a evaporator should absorb heat");
            assertTrue(mb.qCond() > 0.0, "loop-b condenser should reject heat into mixed room");

            double storedAfterSum = sum(r.roomStoredHeatAfter());
            double steamUAfter = steamTotalU(loops);
            double w = 0.0;
            double qLossEnv = 0.0;
            double qRelief = 0.0;
            double qOpen = 0.0;
            for (SteamLoopState l : loops) {
                LoopStepMetrics m = r.loopMetrics().get(l.loopId());
                w += m.wMech();
                qLossEnv += m.qLossEnv();
                qRelief += m.qRelief();
                qOpen += m.qOpenExhaust();
            }
            heatLedger.recordSteamSubstep(DT, storedAfterSum + steamUAfter, sum(explicitHeat),
                    sum(r.envLoss()), sum(r.ductLoss()), 0.0, w, qLossEnv, qRelief, qOpen, 0.0);
            for (int i = 0; i < loops.size(); i++) {
                LoopStepMetrics m = r.loopMetrics().get(loops.get(i).loopId());
                SteamLoopState a = loops.get(i);
                massLedgers[i].recordSubstep(DT, a.waterMassKg(), a.condensateMassKg(),
                        a.highSteamMassKg(), a.lowSteamMassKg(), 0.0, 0.0, m.dmRelief(), m.dmOpenExhaust());
                assertTrue(massLedgers[i].maxSubstepResidual() < 0.01);
            }
            stored = r.roomStoredHeatAfter();
        }
        assertTrue(heatLedger.maxSubstepResidualPerSec() < 0.01);
        assertTrue(Math.abs(heatLedger.cumulativeResidual()) < 1e-6);

        // Steady-state single-loop check: Q_cond == Q_evap - W_mech - Q_loss within 1e-3.
        double[] steadyCaps = {1.0e7, 1.0e7};
        double[] steadyStored = storedFromTemps(steadyCaps, 190.0, 80.0);
        double[] steadyEnv = {0.0, 0.0};
        double[] steadyExplicit = {0.0, 0.0};
        List<SteamBranchSpec> steadyBranches = List.of(
                new SteamBranchSpec("steady", 0, 1, 0, 0.5, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> steadyLoops = new ArrayList<>(List.of(
                loop("steady", 10000.0, 0.0, 1.0, 1.0, 500.0, 500.0, 4.0, 4.0)));
        List<SteamLoopState> prev = snapshots(steadyLoops);
        LoopStepMetrics lastMetrics = null;
        boolean reachedSteady = false;
        for (int step = 0; step < 5000; step++) {
            SolverStepResult r = solver.stepComponent(DT, new ComponentInput(params, steadyCaps, steadyStored,
                    steadyEnv, steadyExplicit, List.of(), steadyBranches, steadyLoops));
            assertTrue(r.committed());
            assertTrue(plantHeatResidualPerSec(r, steadyStored, steadyExplicit, prev, steadyLoops, DT) < 0.01);
            assertTrue(plantMassResidualKg(prev, steadyLoops, r) < 0.01);
            SteamLoopState after = steadyLoops.get(0);
            double deltaU = Math.abs((after.highSteamInternalU() + after.lowSteamInternalU())
                    - (prev.get(0).highSteamInternalU() + prev.get(0).lowSteamInternalU()));
            double deltaM = Math.abs(after.highSteamMassKg() - prev.get(0).highSteamMassKg())
                    + Math.abs(after.lowSteamMassKg() - prev.get(0).lowSteamMassKg());
            lastMetrics = r.loopMetrics().get("steady");
            steadyStored = r.roomStoredHeatAfter();
            if (deltaU < 1e-4 && deltaM < 1e-7) {
                reachedSteady = true;
                break;
            }
            prev = snapshots(steadyLoops);
        }
        assertTrue(reachedSteady, "steady loop did not converge");
        assertTrue(lastMetrics.qEvap() > 0.0);
        assertTrue(lastMetrics.qCond() > 0.0);
        assertTrue(lastMetrics.wMech() >= 0.0);
        double expectedQCond = lastMetrics.qEvap() - lastMetrics.wMech()
                - (lastMetrics.qLossToRoom() + lastMetrics.qLossEnv());
        assertEquals(expectedQCond, lastMetrics.qCond(), 1e-3);
    }

    @Test
    void traversalOrderPermutationProducesIdenticalState() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams custom = customParams(5000.0, 8, 4);
        SimParams params = simWith(custom);
        double[] capacities = {10.0, 20.0, 15.0};
        double[] stored = storedFromTemps(capacities, 130.0, 80.0, 40.0);
        double[] envG = {0.5, 1.0, 2.0};
        double[] explicitHeat = {30.0, 0.0, 0.0};
        List<ThermalEdge> forwardEdges = List.of(
                new ThermalEdge.DirectGrille(0, 1, 0.5),
                new ThermalEdge.OpenSharedDoor(1, 2, 1),
                new ThermalEdge.DuctLink(0, 2, 3, 0.5, 0.5, 0.4, true));
        List<ThermalEdge> reversedEdges = new ArrayList<>(forwardEdges);
        java.util.Collections.reverse(reversedEdges);
        List<SteamBranchSpec> forwardBranches = List.of(
                new SteamBranchSpec("perm-loop-a", 0, 1, 1, 0.5, 1, false, 450.0, SteamWorkRegime.NORMAL),
                new SteamBranchSpec("perm-loop-b", 0, 2, 0, 0.8, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamBranchSpec> reversedBranches = new ArrayList<>(forwardBranches);
        java.util.Collections.reverse(reversedBranches);

        List<SteamLoopState> forwardLoops = new ArrayList<>(List.of(
                loop("perm-loop-a", 50.0, 0.0, 1.0, 0.5, 500.0, 250.0, 4.0, 4.0),
                loop("perm-loop-b", 50.0, 0.0, 1.5, 1.0, 750.0, 500.0, 4.0, 4.0)));
        List<SteamBranchSpec> forwardOrder = List.of(forwardBranches.get(0), forwardBranches.get(1));
        SolverStepResult forwardResult = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, explicitHeat, forwardEdges, forwardOrder, forwardLoops));
        assertTrue(forwardResult.committed());

        List<SteamLoopState> reversedLoops = new ArrayList<>(List.of(
                loop("perm-loop-b", 50.0, 0.0, 1.5, 1.0, 750.0, 500.0, 4.0, 4.0),
                loop("perm-loop-a", 50.0, 0.0, 1.0, 0.5, 500.0, 250.0, 4.0, 4.0)));
        SolverStepResult reversedResult = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, explicitHeat, reversedEdges, reversedBranches, reversedLoops));
        assertTrue(reversedResult.committed());

        for (int i = 0; i < capacities.length; i++) {
            assertEquals(forwardResult.roomEndTempC()[i], reversedResult.roomEndTempC()[i], 1e-9,
                    "temperature mismatch at room " + i);
        }
        List<SteamLoopState> forwardAfter = new ArrayList<>();
        forwardAfter.add(forwardLoops.get(0));
        forwardAfter.add(forwardLoops.get(1));
        for (SteamLoopState f : forwardAfter) {
            SteamLoopState rev = findLoop(reversedLoops, f.loopId());
            assertEquals(f.waterMassKg(), rev.waterMassKg(), 1e-9, f.loopId() + " water");
            assertEquals(f.condensateMassKg(), rev.condensateMassKg(), 1e-9, f.loopId() + " cond");
            assertEquals(f.highSteamMassKg(), rev.highSteamMassKg(), 1e-9, f.loopId() + " high mass");
            assertEquals(f.lowSteamMassKg(), rev.lowSteamMassKg(), 1e-9, f.loopId() + " low mass");
            assertEquals(f.highSteamInternalU(), rev.highSteamInternalU(), 1e-9, f.loopId() + " high U");
            assertEquals(f.lowSteamInternalU(), rev.lowSteamInternalU(), 1e-9, f.loopId() + " low U");
            LoopStepMetrics mf = forwardResult.loopMetrics().get(f.loopId());
            LoopStepMetrics mr = reversedResult.loopMetrics().get(f.loopId());
            assertEquals(mf.suOutput(), mr.suOutput(), 1e-9, f.loopId() + " SU");
            assertEquals(mf.qEvap(), mr.qEvap(), 1e-9, f.loopId() + " qEvap");
            assertEquals(mf.qCond(), mr.qCond(), 1e-9, f.loopId() + " qCond");
        }
    }

    @Test
    void quarterStepRefinementMatchesWithinTolerance() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams custom = customParams(5000.0, 8, 4);
        SimParams params = simWith(custom);
        double[] capacities = {40.0, 120.0};
        double[] stored = storedFromTemps(capacities, 140.0, 40.0);
        double[] envG = {0.2, 0.5};
        List<ThermalEdge> edges = List.of(new ThermalEdge.DirectGrille(0, 1, 0.2));
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("quarter", 0, 1, -1, 0.1, 1, false, 450.0, SteamWorkRegime.NORMAL));

        // One dt = 0.25 step.
        double[] singleExplicit = {20.0, 0.0};
        List<SteamLoopState> singleLoops = new ArrayList<>(List.of(
                loop("quarter", 100.0, 0.0, 2.0, 1.0, 1000.0, 500.0, 4.0, 4.0)));
        List<SteamLoopState> singleBefore = snapshots(singleLoops);
        SolverStepResult single = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, singleExplicit, edges, branches, singleLoops));
        assertTrue(single.committed());
        assertTrue(plantHeatResidualPerSec(single, stored, singleExplicit, singleBefore, singleLoops, DT) < 1e-6);
        assertTrue(plantMassResidualKg(singleBefore, singleLoops, single) < 1e-6);

        // Four dt = 0.0625 substeps with proportionally scaled explicit heat.
        double[] fineStored = stored.clone();
        double[] fineExplicit = {5.0, 0.0};
        List<SteamLoopState> fineLoops = new ArrayList<>(List.of(
                loop("quarter", 100.0, 0.0, 2.0, 1.0, 1000.0, 500.0, 4.0, 4.0)));
        double totalFineHeat = 0.0;
        for (int i = 0; i < 4; i++) {
            List<SteamLoopState> fineBefore = snapshots(fineLoops);
            double fineDt = 0.0625;
            SolverStepResult r = solver.stepComponent(fineDt, new ComponentInput(params, capacities, fineStored,
                    envG, fineExplicit, edges, branches, fineLoops));
            assertTrue(r.committed());
            assertTrue(plantHeatResidualPerSec(r, fineStored, fineExplicit, fineBefore, fineLoops, fineDt) < 1e-6);
            assertTrue(plantMassResidualKg(fineBefore, fineLoops, r) < 1e-6);
            totalFineHeat += r.loopMetrics().get("quarter").wMech();
            fineStored = r.roomStoredHeatAfter();
        }
        double totalSingleWork = single.loopMetrics().get("quarter").wMech();
        for (int i = 0; i < capacities.length; i++) {
            assertEquals(single.roomEndTempC()[i], AMBIENT + fineStored[i] / capacities[i], 0.05,
                    "temperature drift room " + i);
        }
        SteamLoopState fs = singleLoops.get(0);
        SteamLoopState ff = fineLoops.get(0);
        assertEquals(fs.waterMassKg(), ff.waterMassKg(), 0.01, "water mass drift");
        assertEquals(fs.condensateMassKg(), ff.condensateMassKg(), 0.01, "cond mass drift");
        assertEquals(fs.highSteamMassKg(), ff.highSteamMassKg(), 0.01, "high mass drift");
        assertEquals(fs.lowSteamMassKg(), ff.lowSteamMassKg(), 0.01, "low mass drift");
        assertEquals(fs.highSteamInternalU(), ff.highSteamInternalU(), 1.0, "high U drift");
        assertEquals(fs.lowSteamInternalU(), ff.lowSteamInternalU(), 1.0, "low U drift");
        assertEquals(totalSingleWork, totalFineHeat, Math.max(0.10 * Math.abs(totalSingleWork), 1e-6),
                "mechanical work drift");
    }

    @Test
    void budgetExhaustionCommitsZeroAndRaisesFault() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams injected = customParams(1.0, 1, 0);
        SimParams params = simWith(injected);
        double[] capacities = {1.2};
        double[] stored = storedFromTemps(capacities, 110.0);
        double[] envG = {0.0};
        double[] explicitHeat = {0.0};
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("stiff-a", 0, -1, -1, 1.0, 0, false, 450.0, SteamWorkRegime.NORMAL),
                new SteamBranchSpec("stiff-b", 0, -1, -1, 1.0, 0, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> loops = new ArrayList<>(List.of(
                loop("stiff-a", 10.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.25, 0.25),
                loop("stiff-b", 10.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.25, 0.25)));
        List<SteamLoopState> loopSnapshots = snapshots(loops);
        double[] storedBefore = stored.clone();

        SolverStepResult result = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, explicitHeat, List.of(), branches, loops));

        assertFalse(result.committed());
        assertTrue(result.solverFault());
        assertArrayBitwiseEquals(storedBefore, stored);
        assertArrayBitwiseEquals(storedBefore, result.roomStoredHeatAfter());
        assertArrayBitwiseEquals(storedBefore, stored);
        assertLoopBitwiseEquals(loopSnapshots, loops);
    }

    @Test
    void substepFallbackCommitsWithTimeWeightedRpmAndResidualBounds() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        // maxIter = 4 is too few for the full 0.25 s step (base attempt fails),
        // but halving dt converges within the substep budget.
        SteamParams params = customParams(1.0, 4, 4);
        SimParams simParams = simWith(params);
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("fallback", 0, 1, 0, 0.5, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> loops = new ArrayList<>(List.of(
                loop("fallback", 10.0, 0.0, 0.5, 0.0, 250.0, 0.0, 4.0, 4.0)));
        // Independent loop copies used to reproduce the accepted substeps and
        // prove rpmTarget is their time-weighted average (not the final substep).
        List<SteamLoopState> referenceLoops = new ArrayList<>(List.of(
                loop("fallback", 10.0, 0.0, 0.5, 0.0, 250.0, 0.0, 4.0, 4.0)));
        // The branch references coldRoomIdx 1, so provide a second room.
        double[] twoCaps = {1.2, 1.2};
        double[] twoStored = storedFromTemps(twoCaps, 130.0, 30.0);
        List<SteamLoopState> before = snapshots(loops);

        SolverStepResult result = solver.stepComponent(DT, new ComponentInput(simParams, twoCaps, twoStored,
                new double[]{0.0, 0.0}, new double[]{0.0, 0.0}, List.of(), branches, loops));
        assertTrue(result.committed(), "substep fallback must commit successfully");
        assertFalse(result.solverFault(), "committed fallback must not raise a solver fault");
        assertTrue(result.subsplitsUsed() > 0,
                "base attempt must fail and use substeps, got subsplits=" + result.subsplitsUsed());
        LoopStepMetrics m = result.loopMetrics().get("fallback");
        assertTrue(m.suOutput() > 0.0, "committed fallback must produce positive SU");
        assertTrue(m.rpmTarget() > 0.0, "committed fallback must report positive time-weighted RPM");

        // Replay the same accepted substeps externally with dtSub = DT / nSub
        // and verify the aggregated rpmTarget equals the time-weighted average.
        int nSub = 1 << result.subsplitsUsed();
        assertTrue(nSub >= 2, "fallback must split into at least two substeps, got " + nSub);
        double dtSub = DT / nSub;
        double[] refStored = twoStored.clone();
        double weightedRpmSum = 0.0;
        double weightedSuSum = 0.0;
        double lastSubstepRpm = 0.0;
        for (int s = 0; s < nSub; s++) {
            SolverStepResult ref = solver.stepComponent(dtSub, new ComponentInput(
                    simParams, twoCaps, refStored,
                    new double[]{0.0, 0.0}, new double[]{0.0, 0.0},
                    List.of(), branches, referenceLoops));
            assertTrue(ref.committed(), "reference substep " + s + " must commit");
            assertEquals(0, ref.subsplitsUsed(),
                    "reference substep " + s + " should converge without further splits");
            LoopStepMetrics refM = ref.loopMetrics().get("fallback");
            weightedRpmSum += refM.rpmTarget();
            weightedSuSum += refM.suOutput();
            lastSubstepRpm = refM.rpmTarget();
            refStored = ref.roomStoredHeatAfter();
        }
        double expectedWeightedRpm = weightedRpmSum / nSub;
        assertEquals(expectedWeightedRpm, m.rpmTarget(), 1e-9,
                "rpmTarget must equal the time-weighted average of accepted substeps");
        assertEquals(weightedSuSum / nSub, m.suOutput(), 1e-9,
                "suOutput must equal the time-weighted average of accepted substep SU");
        assertTrue(Math.abs(m.rpmTarget() - lastSubstepRpm) > 1e-6,
                "fixture must make final-substep RPM differ from the weighted average: final="
                        + lastSubstepRpm + " weighted=" + m.rpmTarget());
        assertTrue(Math.abs(m.rpmTarget() - expectedWeightedRpm) < Math.abs(m.rpmTarget() - lastSubstepRpm),
                "weighted average must be closer to the aggregate than the final substep");
        assertEquals(SteamLoopState.computeBaseCapacity(m.suOutput(), m.rpmTarget()), m.baseCapacity(), 1e-12,
                "baseCapacity must stay consistent with aggregated SU and rpmTarget");
        assertEquals((m.wMech() / DT) * params.kSuPerU(), m.suOutput(), 1e-9,
                "suOutput must be total work over original dt");
        assertTrue(result.maxHeatResidualPerSec() < 0.01,
                "fallback heat residual must stay below 0.01 U/s, got " + result.maxHeatResidualPerSec());
        assertTrue(result.maxMassResidualKg() < 0.01,
                "fallback mass residual must stay below 0.01 kg, got " + result.maxMassResidualKg());
        assertTrue(plantHeatResidualPerSec(result, twoStored, new double[]{0.0, 0.0}, before, loops, DT) < 0.01);
        assertTrue(plantMassResidualKg(before, loops, result) < 0.01);
        assertLoopResiduals(before, loops, result, DT);
    }

    @Test
    void backDrivenRegimeExtractsNoWorkAndProvidesNoReverseEnergy() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SimParams params = simWith(customParams(5000.0, 8, 4));
        double[] capacities = {20.0};
        double[] stored = storedFromTemps(capacities, 130.0);
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("back-driven", -1, -1, 0, 0.0, 0, false, 450.0, SteamWorkRegime.BACK_DRIVEN));
        List<SteamLoopState> loops = new ArrayList<>(List.of(
                loop("back-driven", 0.0, 0.0, 1.0, 0.2, 500.0, 100.0, 4.0, 4.0)));
        List<SteamLoopState> before = snapshots(loops);
        SolverStepResult r = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                new double[]{0.0}, new double[]{0.0}, List.of(), branches, loops));
        assertTrue(r.committed());
        assertFalse(r.solverFault());
        LoopStepMetrics m = r.loopMetrics().get("back-driven");
        assertEquals(0.0, m.wMech(), 0.0, "BACK_DRIVEN must produce zero mechanical work");
        assertEquals(0.0, m.dmWork(), 0.0, "BACK_DRIVEN must not draw steam through the piston");
        assertEquals(0.0, m.suOutput(), 0.0, "BACK_DRIVEN must report zero SU output");
        assertEquals(0.0, m.rpmTarget(), 0.0, "BACK_DRIVEN must target zero RPM");
        assertEquals(0.0, m.baseCapacity(), 0.0, "BACK_DRIVEN must report zero base capacity");
        assertEquals(0.0, m.qLossToRoom() + m.qLossEnv(), 0.0, "BACK_DRIVEN dissipation must be zero");
        // One-way clutch: high/low steam inventories and enthalpies stay bitwise untouched.
        SteamLoopState after = loops.getFirst();
        SteamLoopState was = before.getFirst();
        assertEquals(was.highSteamMassKg(), after.highSteamMassKg(), 0.0);
        assertEquals(was.lowSteamMassKg(), after.lowSteamMassKg(), 0.0);
        assertEquals(was.highSteamInternalU(), after.highSteamInternalU(), 0.0);
        assertEquals(was.lowSteamInternalU(), after.lowSteamInternalU(), 0.0);
        assertEquals(130.0, r.roomEndTempC()[0], 1e-9, "no coupling -> room temperature unchanged");
        assertTrue(plantHeatResidualPerSec(r, stored, new double[]{0.0}, before, loops, DT) < 0.01);
        assertTrue(plantMassResidualKg(before, loops, r) < 0.01);
        assertLoopResiduals(before, loops, r, DT);
    }

    @Test
    void noLoadRegimeIdlesAtFullRpmWithoutNetWork() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams p = customParams(5000.0, 8, 4);
        SimParams params = simWith(p);
        double[] capacities = {20.0};
        double[] stored = storedFromTemps(capacities, 130.0);
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("no-load", -1, -1, -1, 0.0, 0, false, 450.0, SteamWorkRegime.NO_LOAD));
        List<SteamLoopState> loops = new ArrayList<>(List.of(
                loop("no-load", 0.0, 0.0, 1.0, 0.0, 500.0, 0.0, 4.0, 4.0)));
        List<SteamLoopState> before = snapshots(loops);
        double pLow0 = loops.getFirst().gaugePressureLowKpa(p);
        double pHigh0 = loops.getFirst().gaugePressureHighKpa(p);
        double deltaP = pHigh0 - pLow0;
        assertTrue(deltaP > 0.0, "fixture must have positive deltaP");
        SolverStepResult r = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                new double[]{0.0}, new double[]{0.0}, List.of(), branches, loops));
        assertTrue(r.committed());
        LoopStepMetrics m = r.loopMetrics().get("no-load");
        assertEquals(p.rpmMax(), m.rpmTarget(), 0.0, "NO_LOAD must hold full target RPM");
        assertEquals(0.0, m.wMech(), 0.0, "NO_LOAD must produce zero net mechanical work");
        assertEquals(0.0, m.suOutput(), 0.0, "NO_LOAD SU output must be zero");
        assertEquals(0.0, m.baseCapacity(), 0.0, "NO_LOAD zero SU must report zero base capacity");
        double expectedIdleWork = 0.1 * p.dPiston() * deltaP * DT;
        assertEquals(expectedIdleWork, m.dmWork(), 1e-12,
                "NO_LOAD idle leak must be 10% of full displacement flow");
        double eIn = m.dmWork() * 500.0; // h_high = U/M = 500 U/kg
        assertEquals(p.etaLoss() * eIn, m.qLossToRoom() + m.qLossEnv(), 1e-9,
                "NO_LOAD dissipation must equal etaLoss * E_in");
        assertEquals(0.0, m.qLossToRoom(), 0.0, "no piston room -> dissipation goes to environment ledger");
        assertEquals(130.0, r.roomEndTempC()[0], 1e-9, "no coupling -> room temperature unchanged");
        assertTrue(plantHeatResidualPerSec(r, stored, new double[]{0.0}, before, loops, DT) < 0.01);
        assertTrue(plantMassResidualKg(before, loops, r) < 0.01);
        assertLoopResiduals(before, loops, r, DT);
    }

    @Test
    void fullDrainReliefAndOpenExhaustPathsVentAllSteam() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams p = customParams(5000.0, 8, 4);
        SimParams params = simWith(p);

        // Back-driven frozen piston so relief is the only mass sink.
        List<SteamBranchSpec> reliefBranches = List.of(
                new SteamBranchSpec("relief-drain", -1, -1, -1, 0.0, 0, false, 1.0, SteamWorkRegime.BACK_DRIVEN));
        List<SteamLoopState> reliefLoops = new ArrayList<>(List.of(
                loop("relief-drain", 0.0, 0.0, 0.001, 0.0, 50.0, 0.0, 4.0, 4.0)));
        double reliefHighP = reliefLoops.getFirst().gaugePressureHighKpa(p);
        assertTrue(reliefHighP > 1.0, "fixture high pressure must exceed the 1 kPa relief setpoint");
        List<SteamLoopState> reliefBefore = snapshots(reliefLoops);
        SolverStepResult reliefResult = solver.stepComponent(DT, new ComponentInput(params,
                new double[]{20.0}, storedFromTemps(new double[]{20.0}, 40.0),
                new double[]{0.0}, new double[]{0.0}, List.of(), reliefBranches, reliefLoops));
        assertTrue(reliefResult.committed());
        LoopStepMetrics rm = reliefResult.loopMetrics().get("relief-drain");
        assertEquals(0.001, rm.dmRelief(), 1e-15, "relief must fully drain all high steam mass");
        assertEquals(50.0, rm.qRelief(), 1e-12, "relief must carry all high steam enthalpy");
        assertEquals(0.0, rm.dmOpenExhaust(), 0.0);
        assertEquals(0.0, reliefLoops.getFirst().highSteamMassKg(), 0.0, "M_high must be fully vented");
        assertEquals(0.0, reliefLoops.getFirst().highSteamInternalU(), 0.0, "U_high must be fully vented");
        assertTrue(plantHeatResidualPerSec(reliefResult, storedFromTemps(new double[]{20.0}, 40.0),
                new double[]{0.0}, reliefBefore, reliefLoops, DT) < 0.01);
        assertTrue(plantMassResidualKg(reliefBefore, reliefLoops, reliefResult) < 0.01);
        assertLoopResiduals(reliefBefore, reliefLoops, reliefResult, DT);

        // Open exhaust full drain on the low-pressure chamber.
        List<SteamBranchSpec> exhaustBranches = List.of(
                new SteamBranchSpec("exhaust-drain", -1, -1, -1, 0.0, 0, true, 450.0, SteamWorkRegime.BACK_DRIVEN));
        List<SteamLoopState> exhaustLoops = new ArrayList<>(List.of(
                loop("exhaust-drain", 0.0, 0.0, 0.0, 0.001, 0.0, 50.0, 4.0, 4.0)));
        double exhaustLowP = exhaustLoops.getFirst().gaugePressureLowKpa(p);
        assertTrue(exhaustLowP > 0.0, "fixture low pressure must be positive to open exhaust");
        List<SteamLoopState> exhaustBefore = snapshots(exhaustLoops);
        SolverStepResult exhaustResult = solver.stepComponent(DT, new ComponentInput(params,
                new double[]{20.0}, storedFromTemps(new double[]{20.0}, 40.0),
                new double[]{0.0}, new double[]{0.0}, List.of(), exhaustBranches, exhaustLoops));
        assertTrue(exhaustResult.committed());
        LoopStepMetrics em = exhaustResult.loopMetrics().get("exhaust-drain");
        assertEquals(0.001, em.dmOpenExhaust(), 1e-15, "open exhaust must fully vent all low steam mass");
        assertEquals(50.0, em.qOpenExhaust(), 1e-12, "open exhaust must carry all low steam enthalpy");
        assertEquals(0.0, em.dmRelief(), 0.0);
        assertEquals(0.0, exhaustLoops.getFirst().lowSteamMassKg(), 0.0, "M_low must be fully vented");
        assertEquals(0.0, exhaustLoops.getFirst().lowSteamInternalU(), 0.0, "U_low must be fully vented");
        assertTrue(plantHeatResidualPerSec(exhaustResult, storedFromTemps(new double[]{20.0}, 40.0),
                new double[]{0.0}, exhaustBefore, exhaustLoops, DT) < 0.01);
        assertTrue(plantMassResidualKg(exhaustBefore, exhaustLoops, exhaustResult) < 0.01);
        assertLoopResiduals(exhaustBefore, exhaustLoops, exhaustResult, DT);
    }

    @Test
    void stalledPistonRaisesCondenserHeatLoad() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams custom = customParams(5000.0, 8, 4);
        SimParams params = simWith(custom);
        double[] capacities = {60.0, 60.0};
        double[] stored = storedFromTemps(capacities, 130.0, 30.0);
        double[] envG = {0.0, 0.0};
        double[] explicitHeat = {0.0, 0.0};

        List<SteamBranchSpec> normalBranches = List.of(
                new SteamBranchSpec("stall-normal", 0, 1, -1, 1.0, 1, false, 450.0, SteamWorkRegime.NORMAL));
        List<SteamLoopState> normalLoops = new ArrayList<>(List.of(
                loop("stall-normal", 10.0, 0.0, 2.0, 0.01, 1000.0, 5.0, 4.0, 4.0)));
        SolverStepResult normal = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, explicitHeat, List.of(), normalBranches, normalLoops));
        assertTrue(normal.committed());
        LoopStepMetrics normalMetrics = normal.loopMetrics().get("stall-normal");

        List<SteamBranchSpec> stallBranches = List.of(
                new SteamBranchSpec("stall-stalled", 0, 1, -1, 1.0, 1, false, 450.0, SteamWorkRegime.OVERLOAD_STALL));
        List<SteamLoopState> stallLoops = new ArrayList<>(List.of(
                loop("stall-stalled", 10.0, 0.0, 2.0, 0.01, 1000.0, 5.0, 4.0, 4.0)));
        SolverStepResult stall = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                envG, explicitHeat, List.of(), stallBranches, stallLoops));
        assertTrue(stall.committed());
        LoopStepMetrics stallMetrics = stall.loopMetrics().get("stall-stalled");

        assertEquals(0.0, stallMetrics.wMech(), 0.0, "stalled piston must produce zero work");
        assertTrue(stallMetrics.qCond() > normalMetrics.qCond(),
                "stalled qCond " + stallMetrics.qCond() + " should exceed normal " + normalMetrics.qCond());
        assertTrue(normalMetrics.wMech() > 0.0);
    }

    @Test
    void thirtyGameMinuteAsymmetricLoopDualConservation() {
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver();
        SteamParams custom = customParams(5000.0, 8, 4);
        SimParams params = simWith(custom);

        // Asymmetric 2-room network.
        runLongNetwork(solver, params, 7200,
                new double[]{30.0, 20.0},
                new double[]{140.0, 35.0},
                new double[]{0.4, 1.5},
                new double[]{40.0, 0.0},
                List.of(
                        new ThermalEdge.DirectGrille(0, 1, 0.3),
                        new ThermalEdge.DuctLink(0, 1, 3, 0.4, 0.4, 0.6, true)),
                List.of(new SteamBranchSpec("net2-loop", 0, 1, 0, 0.5, 1, false, 250.0, SteamWorkRegime.NORMAL)),
                List.of(loop("net2-loop", 5000.0, 0.0, 1.0, 1.0, 500.0, 500.0, 4.0, 4.0)));

        // Asymmetric 3-room network with two loops sharing a cold room and exercising open exhaust.
        runLongNetwork(solver, params, 7200,
                new double[]{40.0, 25.0, 15.0},
                new double[]{135.0, 110.0, 40.0},
                new double[]{0.3, 0.8, 2.0},
                new double[]{50.0, 20.0, 0.0},
                List.of(
                        new ThermalEdge.DirectGrille(0, 1, 0.4),
                        new ThermalEdge.OpenSharedDoor(1, 2, 1),
                        new ThermalEdge.DuctLink(0, 2, 5, 0.3, 0.5, 0.8, true)),
                List.of(
                        new SteamBranchSpec("net3-a", 0, 2, 0, 0.6, 1, false, 300.0, SteamWorkRegime.NORMAL),
                        new SteamBranchSpec("net3-b", 1, 2, 1, 0.4, 1, true, 300.0, SteamWorkRegime.NORMAL)),
                List.of(
                        loop("net3-a", 5000.0, 0.0, 1.0, 1.0, 500.0, 500.0, 4.0, 4.0),
                        loop("net3-b", 5000.0, 0.0, 0.8, 0.8, 400.0, 400.0, 4.0, 4.0)));
    }

    private static void runLongNetwork(
            ComponentThermalSteamSolver solver,
            SimParams params,
            int steps,
            double[] capacities,
            double[] startTempsC,
            double[] envG,
            double[] explicitHeat,
            List<ThermalEdge> edges,
            List<SteamBranchSpec> branches,
            List<SteamLoopState> loops) {
        double[] stored = storedFromTemps(capacities, startTempsC);
        HeatLedger heatLedger = new HeatLedger(sum(stored) + steamTotalU(loops));
        SteamMassLedger[] massLedgers = new SteamMassLedger[loops.size()];
        for (int i = 0; i < loops.size(); i++) {
            massLedgers[i] = new SteamMassLedger(loopMass(loops.get(i)));
        }
        double[] cumulativeLoopHeatResidual = new double[loops.size()];
        for (int step = 0; step < steps; step++) {
            List<SteamLoopState> before = snapshots(loops);
            SolverStepResult r = solver.stepComponent(DT, new ComponentInput(params, capacities, stored,
                    envG, explicitHeat, edges, branches, loops));
            assertTrue(r.committed(), "step " + step + " failed to commit with fault=" + r.solverFault());
            assertFalse(r.solverFault());
            for (int i = 0; i < capacities.length; i++) {
                double t = r.roomEndTempC()[i];
                assertTrue(Double.isFinite(t), "non-finite temperature");
                assertTrue(t >= 0.0, "negative temperature " + t + " at step " + step);
            }
            assertTrue(plantHeatResidualPerSec(r, stored, explicitHeat, before, loops, DT) < 0.01,
                    "plant heat residual at step " + step);
            assertTrue(plantMassResidualKg(before, loops, r) < 0.01, "plant mass residual at step " + step);
            double totalW = 0.0;
            double totalQLossEnv = 0.0;
            double totalQRelief = 0.0;
            double totalQOpen = 0.0;
            for (int i = 0; i < loops.size(); i++) {
                SteamLoopState b = before.get(i);
                SteamLoopState a = loops.get(i);
                LoopStepMetrics m = r.loopMetrics().get(b.loopId());
                assertTrue(loopHeatResidualPerSec(b, a, m, DT) < 0.01,
                        b.loopId() + " loop heat residual at step " + step);
                assertTrue(loopMassResidualKg(b, a, m) < 0.01,
                        b.loopId() + " loop mass residual at step " + step);
                cumulativeLoopHeatResidual[i] += loopHeatResidualSignedU(b, a, m);
                totalW += m.wMech();
                totalQLossEnv += m.qLossEnv();
                totalQRelief += m.qRelief();
                totalQOpen += m.qOpenExhaust();
                massLedgers[i].recordSubstep(DT, a.waterMassKg(), a.condensateMassKg(),
                        a.highSteamMassKg(), a.lowSteamMassKg(), 0.0, 0.0, m.dmRelief(), m.dmOpenExhaust());
                assertTrue(massLedgers[i].maxSubstepResidual() < 0.01);
                assertTrue(a.waterMassKg() >= 0.0 && a.condensateMassKg() >= 0.0
                        && a.highSteamMassKg() >= 0.0 && a.lowSteamMassKg() >= 0.0,
                        "negative inventory at step " + step);
                assertTrue(a.highSteamInternalU() >= 0.0 && a.lowSteamInternalU() >= 0.0,
                        "negative steam enthalpy at step " + step);
            }
            heatLedger.recordSteamSubstep(DT, sum(r.roomStoredHeatAfter()) + steamTotalU(loops),
                    sum(explicitHeat), sum(r.envLoss()), sum(r.ductLoss()), 0.0,
                    totalW, totalQLossEnv, totalQRelief, totalQOpen, 0.0);
            assertTrue(heatLedger.maxSubstepResidualPerSec() < 0.01);
            stored = r.roomStoredHeatAfter();
        }
        assertTrue(Math.abs(heatLedger.cumulativeResidual()) < 1e-6,
                "cumulative heat drift " + heatLedger.cumulativeResidual());
        for (int i = 0; i < loops.size(); i++) {
            assertTrue(Math.abs(massLedgers[i].cumulativeResidual()) < 1e-6,
                    loops.get(i).loopId() + " cumulative mass drift " + massLedgers[i].cumulativeResidual());
            assertTrue(Math.abs(cumulativeLoopHeatResidual[i]) < 1e-6,
                    loops.get(i).loopId() + " cumulative loop heat drift " + cumulativeLoopHeatResidual[i]);
        }
    }

    private static SteamParams customParams(double condCapKgPerPipe, int maxIter, int maxSubsplits) {
        SteamParams d = SteamParams.defaults();
        return new SteamParams(
                d.pAtmKpa(), d.pMaxKpa(), d.latentHeatHfg(), d.kEvap(), d.kCond(),
                d.kEos(), d.vCell(), d.vMin(), condCapKgPerPipe, d.dPiston(),
                d.etaMech(), d.etaCap(), d.etaLoss(), d.kSuPerU(), d.kRpm(),
                d.pRatedKpa(), d.rpmMax(), d.pReliefDefaultKpa(),
                d.solidThermalMassPerBrick(), d.openExhaustCoeff(), d.reliefCoeff(),
                maxIter, maxSubsplits, d.saturationCurve());
    }

    private static SimParams simWith(SteamParams steamParams) {
        return SimParams.defaults().withSteamParams(steamParams);
    }

    private static double[] storedFromTemps(double[] capacities, double... tempsC) {
        double[] out = new double[capacities.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = capacities[i] * (tempsC[i] - AMBIENT);
        }
        return out;
    }

    private static SteamLoopState loop(String id, double waterKg, double condKg, double highKg, double lowKg,
                                       double highU, double lowU, double highV, double lowV) {
        return new SteamLoopState(id, 1L, 0L, waterKg, condKg, highKg, lowKg, highU, lowU, highV, lowV, 0.0);
    }

    private static List<SteamLoopState> snapshots(List<SteamLoopState> loops) {
        List<SteamLoopState> out = new ArrayList<>(loops.size());
        for (SteamLoopState loop : loops) {
            out.add(loop.snapshot());
        }
        return out;
    }

    private static SteamLoopState findLoop(List<SteamLoopState> loops, String id) {
        for (SteamLoopState loop : loops) {
            if (loop.loopId().equals(id)) {
                return loop;
            }
        }
        throw new AssertionError("missing loop " + id);
    }

    private static double sum(double[] values) {
        double total = 0.0;
        for (double value : values) {
            total += value;
        }
        return total;
    }

    private static double loopMass(SteamLoopState s) {
        return s.waterMassKg() + s.condensateMassKg() + s.highSteamMassKg() + s.lowSteamMassKg();
    }

    private static double steamTotalU(List<SteamLoopState> loops) {
        double total = 0.0;
        for (SteamLoopState loop : loops) {
            total += loop.highSteamInternalU() + loop.lowSteamInternalU();
        }
        return total;
    }

    private static double loopHeatResidualSignedU(SteamLoopState before, SteamLoopState after, LoopStepMetrics m) {
        double deltaU = (after.highSteamInternalU() + after.lowSteamInternalU())
                - (before.highSteamInternalU() + before.lowSteamInternalU());
        double packets = m.qEvap() - m.wMech() - (m.qLossToRoom() + m.qLossEnv()) - m.qCond()
                - m.qRelief() - m.qOpenExhaust();
        return deltaU - packets;
    }

    private static double loopHeatResidualPerSec(SteamLoopState before, SteamLoopState after,
                                                 LoopStepMetrics m, double dt) {
        return Math.abs(loopHeatResidualSignedU(before, after, m)) / dt;
    }

    private static double loopMassResidualKg(SteamLoopState before, SteamLoopState after, LoopStepMetrics m) {
        double deltaM = loopMass(after) - loopMass(before);
        double expected = -(m.dmRelief() + m.dmOpenExhaust());
        return Math.abs(deltaM - expected);
    }

    private static double plantHeatResidualPerSec(SolverStepResult result, double[] storedBefore,
                                                  double[] explicitHeatU, List<SteamLoopState> loopsBefore,
                                                  List<SteamLoopState> loopsAfter, double dt) {
        double roomsDelta = sum(result.roomStoredHeatAfter()) - sum(storedBefore);
        double steamDelta = 0.0;
        double w = 0.0;
        double qLossEnv = 0.0;
        double qRelief = 0.0;
        double qOpen = 0.0;
        for (int i = 0; i < loopsBefore.size(); i++) {
            SteamLoopState b = loopsBefore.get(i);
            SteamLoopState a = loopsAfter.get(i);
            steamDelta += (a.highSteamInternalU() + a.lowSteamInternalU())
                    - (b.highSteamInternalU() + b.lowSteamInternalU());
            LoopStepMetrics m = result.loopMetrics().get(b.loopId());
            w += m.wMech();
            qLossEnv += m.qLossEnv();
            qRelief += m.qRelief();
            qOpen += m.qOpenExhaust();
        }
        double rhs = sum(explicitHeatU) - sum(result.envLoss()) - sum(result.ductLoss())
                - w - qLossEnv - qRelief - qOpen;
        return Math.abs((roomsDelta + steamDelta) - rhs) / dt;
    }

    private static double plantMassResidualKg(List<SteamLoopState> loopsBefore, List<SteamLoopState> loopsAfter,
                                              SolverStepResult result) {
        double delta = 0.0;
        double out = 0.0;
        for (int i = 0; i < loopsBefore.size(); i++) {
            SteamLoopState b = loopsBefore.get(i);
            SteamLoopState a = loopsAfter.get(i);
            delta += loopMass(a) - loopMass(b);
            LoopStepMetrics m = result.loopMetrics().get(b.loopId());
            out += m.dmRelief() + m.dmOpenExhaust();
        }
        return Math.abs(delta + out);
    }

    private static void assertLoopResiduals(List<SteamLoopState> before, List<SteamLoopState> after,
                                            SolverStepResult result, double dt) {
        for (int i = 0; i < before.size(); i++) {
            LoopStepMetrics m = result.loopMetrics().get(before.get(i).loopId());
            assertTrue(loopHeatResidualPerSec(before.get(i), after.get(i), m, dt) < 0.01,
                    before.get(i).loopId() + " loop heat residual");
            assertTrue(loopMassResidualKg(before.get(i), after.get(i), m) < 0.01,
                    before.get(i).loopId() + " loop mass residual");
        }
    }

    private static void assertArrayBitwiseEquals(double[] expected, double[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Double.doubleToLongBits(expected[i]), Double.doubleToLongBits(actual[i]),
                    "bitwise mismatch at index " + i);
        }
    }

    private static void assertLoopBitwiseEquals(List<SteamLoopState> expected, List<SteamLoopState> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            SteamLoopState e = expected.get(i);
            SteamLoopState a = actual.get(i);
            assertEquals(e.loopId(), a.loopId());
            assertEquals(e.generation(), a.generation());
            assertEquals(e.lastCommitNonce(), a.lastCommitNonce());
            assertEquals(Double.doubleToLongBits(e.waterMassKg()), Double.doubleToLongBits(a.waterMassKg()));
            assertEquals(Double.doubleToLongBits(e.condensateMassKg()), Double.doubleToLongBits(a.condensateMassKg()));
            assertEquals(Double.doubleToLongBits(e.highSteamMassKg()), Double.doubleToLongBits(a.highSteamMassKg()));
            assertEquals(Double.doubleToLongBits(e.lowSteamMassKg()), Double.doubleToLongBits(a.lowSteamMassKg()));
            assertEquals(Double.doubleToLongBits(e.highSteamInternalU()), Double.doubleToLongBits(a.highSteamInternalU()));
            assertEquals(Double.doubleToLongBits(e.lowSteamInternalU()), Double.doubleToLongBits(a.lowSteamInternalU()));
            assertEquals(Double.doubleToLongBits(e.highChamberVolume()), Double.doubleToLongBits(a.highChamberVolume()));
            assertEquals(Double.doubleToLongBits(e.lowChamberVolume()), Double.doubleToLongBits(a.lowChamberVolume()));
            assertEquals(Double.doubleToLongBits(e.pendingReturnKg()), Double.doubleToLongBits(a.pendingReturnKg()));
        }
    }
}
