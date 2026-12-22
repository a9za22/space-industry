package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver;
import com.spaceindustry.core.steam.ComponentThermalSteamSolver.ComponentInput;
import com.spaceindustry.core.steam.SolverStepResult;
import com.spaceindustry.core.steam.SolverStepResult.LoopStepMetrics;
import com.spaceindustry.core.steam.SteamBranchSpec;
import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamParams;
import com.spaceindustry.core.steam.SteamWorkRegime;
import com.spaceindustry.core.thermal.ThermalEdge;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T15ReachabilityAndBackpressureTest {
    private static final double AMBIENT = 20.0;
    private static final double DT = 0.25;

    // Dual-room demo parameters (west hot room insulated with T1 brick walls,
    // east cold room behind a closed thermal louver). One firebox_grate supplies
    // 540 U/s; a 5 m2 evaporator plate faces the west room and a condenser bank
    // starts with 1 pipe and is doubled to 2 (then 4) to probe envelope capping.
    private static final double ROOM_CAPACITY = 120.0;
    private static final double WEST_ENV_G = 3.4;
    private static final double EAST_ENV_G = 4.6;
    private static final double LOUVER_OPENING = 0.0;
    private static final double FIREBOX_HEAT_POWER_U_PER_S = 540.0;
    private static final double EVAP_PLATE_AREA = 5.0;
    private static final double STEAM_CHAMBER_VOLUME = 4.0;
    private static final double WATER_CHARGE_KG = 100.0;
    private static final int DUAL_ROOM_STEPS = 3600;
    private static final int STEADY_WINDOW = 200;
    private static final double FIXED_HOT_TEMP_C = 138.0;
    private static final double FIXED_PIPE_SWEEP_HOT_TEMP_C = 160.0;
    private static final double FIXED_PIPE_SWEEP_COLD_TEMP_C = 41.0;
    private static final double FIXED_PIPE_SWEEP_PLATE_AREA = 10.0;
    private static final double FIXED_PIPE_SWEEP_RELIEF_KPA = 600.0;

    private record DualRoomSteady(
            double westMeanC, double westMinC, double westMaxC,
            double eastMeanC, double eastMinC, double eastMaxC,
            double suOutput, double pLowKpa, double pHighKpa,
            double totalReturnedMb, double finalLoopMassKg, double maxHeatResidualPerSec,
            double maxMassResidualKg) {
    }

    private record FixedTempSteady(double coldTempC, int pipes, double pLowKpa, double deltaPKpa,
                                   double suOutput, double endHotC, double endColdC, double maxReliefU) {
    }

    @Test
    void hotRoomSustains108To138CAndColdRoomEnvelopeCapsSteadyOutput() {
        SteamParams sp = SteamParams.defaults();
        DualRoomSteady base = runDualRoom(1);
        DualRoomSteady doubled = runDualRoom(2);
        DualRoomSteady quadrupled = runDualRoom(4);

        assertTrue(base.westMeanC >= 108.0 && base.westMeanC <= 138.0,
                "west hot room steady mean must be within [108, 138], got " + base.westMeanC);
        assertTrue(base.westMinC >= 108.0 && base.westMaxC <= 138.0,
                "west hot room steady window must stay in [108, 138], got ["
                        + base.westMinC + ", " + base.westMaxC + "]");
        assertTrue(base.westMaxC < 150.0, "west hot room must stay strictly below 150C smother trigger");
        assertTrue(base.westMaxC - base.westMinC < 0.05,
                "west room must reach steady state, window spread " + (base.westMaxC - base.westMinC));

        assertTrue(base.eastMeanC >= 38.0 && base.eastMeanC <= 44.0,
                "east cold room steady mean must be within [38, 44], got " + base.eastMeanC);
        assertTrue(base.eastMinC >= 38.0 && base.eastMaxC <= 44.0,
                "east cold room steady window must stay in [38, 44], got ["
                        + base.eastMinC + ", " + base.eastMaxC + "]");
        assertTrue(base.eastMaxC - base.eastMinC < 0.05,
                "east room must reach steady state, window spread " + (base.eastMaxC - base.eastMinC));

        assertTrue(base.suOutput > 0.0, "steady SU_output must be positive, got " + base.suOutput);
        assertTrue(base.totalReturnedMb > 0.0, "external fluid pipe return must be active");
        assertEquals(WATER_CHARGE_KG, base.finalLoopMassKg, 1e-6,
                "closed external return loop must conserve total water/steam mass");
        assertTrue(base.maxHeatResidualPerSec < 0.01, "heat residual exceeded tolerance");
        assertTrue(base.maxMassResidualKg < 0.01, "mass residual exceeded tolerance");
        assertTrue(base.pHighKpa < sp.pReliefDefaultKpa(),
                "demo steady state must run below relief setpoint without venting");

        // Cold-room envelope rejection ceiling at the top of the cold band:
        // envCold * (44 - 20) U/s. Mechanical work reported as SU (kSuPerU = 1)
        // cannot be pushed past this cold-side rejection ceiling by stacking pipes,
        // and once low-side backpressure clamps at zero further pipes add nothing.
        double coldRejectionCeilingSu = EAST_ENV_G * (44.0 - AMBIENT) * sp.kSuPerU();
        assertTrue(doubled.suOutput > 0.0, "doubled pipes must still produce positive SU");
        assertTrue(doubled.suOutput <= coldRejectionCeilingSu,
                "doubled N_pipes pushed steady SU " + doubled.suOutput
                        + " past cold-room rejection ceiling " + coldRejectionCeilingSu);
        assertTrue(base.suOutput <= coldRejectionCeilingSu,
                "baseline steady SU exceeds cold-room rejection ceiling");
        assertTrue(quadrupled.suOutput <= coldRejectionCeilingSu,
                "extra pipes pushed steady SU past cold-room rejection ceiling");
        assertEquals(doubled.suOutput, quadrupled.suOutput, 1e-6,
                "extra condenser pipes beyond zero backpressure must not increase steady SU");
        assertTrue(doubled.westMeanC >= 108.0 && doubled.westMeanC <= 138.0,
                "doubled pipes west room out of band: " + doubled.westMeanC);
        assertTrue(doubled.eastMeanC >= 38.0 && doubled.eastMeanC <= 44.0,
                "doubled pipes east room out of band: " + doubled.eastMeanC);
    }

    @Test
    void risingColdRoomTempOrReducedPipesRaisesBackpressureAndDropsSu() {
        // Sweep 1: fixed hot room (138 C) with one condenser pipe; warming the
        // cold room raises low-side saturation pressure and shrinks deltaP/SU.
        double[] coldTemps = {35.0, 38.0, 41.0, 44.0};
        FixedTempSteady previous = null;
        for (double coldTemp : coldTemps) {
            FixedTempSteady current = runFixedTemp(
                    FIXED_HOT_TEMP_C, coldTemp, 1, EVAP_PLATE_AREA, 450.0);
            assertEquals(0.0, current.maxReliefU(), 0.0, "relief valve must not vent in cold sweep");
            if (previous != null) {
                assertTrue(current.pLowKpa > previous.pLowKpa,
                        "P_low must rise monotonically as cold room warms from " + previous.coldTempC
                                + " to " + current.coldTempC + ": " + previous.pLowKpa + " -> " + current.pLowKpa);
                assertTrue(current.deltaPKpa < previous.deltaPKpa,
                        "deltaP must drop monotonically as cold room warms: "
                                + previous.deltaPKpa + " -> " + current.deltaPKpa);
                assertTrue(current.suOutput < previous.suOutput,
                        "SU_output must drop monotonically as cold room warms: "
                                + previous.suOutput + " -> " + current.suOutput);
            }
            previous = current;
        }
        assertTrue(previous.suOutput > 0.0, "hot cold-room end must still produce positive SU");

        // Sweep 2: fixed hot/cold rooms (160 C / 41 C), reducing condenser pipes
        // 4 -> 2 -> 1 raises P_low monotonically and drops deltaP and SU_output.
        int[] pipeCounts = {4, 2, 1};
        FixedTempSteady previousPipes = null;
        for (int pipes : pipeCounts) {
            FixedTempSteady current = runFixedTemp(
                    FIXED_PIPE_SWEEP_HOT_TEMP_C, FIXED_PIPE_SWEEP_COLD_TEMP_C, pipes,
                    FIXED_PIPE_SWEEP_PLATE_AREA, FIXED_PIPE_SWEEP_RELIEF_KPA);
            assertEquals(0.0, current.maxReliefU(), 0.0, "relief valve must not vent in pipe sweep");
            if (previousPipes != null) {
                assertTrue(current.pLowKpa > previousPipes.pLowKpa,
                        "P_low must rise when pipes are reduced from " + previousPipes.pipes
                                + " to " + pipes + ": " + previousPipes.pLowKpa + " -> " + current.pLowKpa);
                assertTrue(current.deltaPKpa < previousPipes.deltaPKpa,
                        "deltaP must drop when pipes are reduced: "
                                + previousPipes.deltaPKpa + " -> " + current.deltaPKpa);
                assertTrue(current.suOutput < previousPipes.suOutput,
                        "SU_output must drop when pipes are reduced: "
                                + previousPipes.suOutput + " -> " + current.suOutput);
            }
            previousPipes = current;
        }
        assertTrue(previousPipes.suOutput > 0.0, "reduced pipes must still leave some work");
    }

    @Test
    void fullCondensateTankTriggersBackpressureEvenInColdRoom() {
        SimParams params = SimParams.defaults();
        SteamParams sp = params.steamParams();
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver(params);

        double[] capacities = {1.0e8, 1.0e8};
        double[] stored = {capacities[0] * (130.0 - AMBIENT), 0.0};
        double[] envG = {0.0, 0.0};
        int pipes = 2;
        double capKg = pipes * sp.condCapKgPerPipe();
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("full-cond", 0, 1, 0, EVAP_PLATE_AREA, pipes, false, 450.0,
                        SteamWorkRegime.NORMAL));
        SteamLoopState loop = new SteamLoopState(
                "full-cond", 1L, 0L,
                WATER_CHARGE_KG, capKg, 0.0, 0.0, 0.0, 0.0,
                STEAM_CHAMBER_VOLUME, STEAM_CHAMBER_VOLUME, 0.0);
        List<SteamLoopState> loops = new ArrayList<>(List.of(loop));
        double initialMassKg = loopTotalMass(loop);

        double pLowStep0 = -1.0;
        double suStep0 = -1.0;
        double pLowStep20 = -1.0;
        double suStep20 = -1.0;
        double pLowStep100 = -1.0;
        double suStep100 = -1.0;
        double pLowStep200 = -1.0;
        double suStep200 = -1.0;
        double finalPLow = -1.0;
        double finalSu = -1.0;
        double maxDmCond = 0.0;

        for (int step = 0; step < 800; step++) {
            SolverStepResult result = solver.stepComponent(DT, new ComponentInput(
                    params, capacities, stored, envG, new double[]{0.0, 0.0},
                    List.of(), branches, loops));
            assertTrue(result.committed(), "full-tank step " + step + " must commit");
            stored = result.roomStoredHeatAfter();
            LoopStepMetrics m = result.loopMetrics().get("full-cond");
            maxDmCond = Math.max(maxDmCond, m.dmCond());

            assertEquals(0.0, m.dmCond(), 0.0,
                    "full condensate tank must force dm_cond == 0.0 at step " + step);
            assertEquals(capKg, loop.condensateMassKg(), 0.0,
                    "M_cond must stay pinned at N_pipes * condCapKgPerPipe");
            assertEquals(20.0, result.roomEndTempC()[1], 1e-9,
                    "cold room must stay fixed at 20C with zero condensation heat");

            double pLow = loop.gaugePressureLowKpa(sp);
            if (step == 0) {
                pLowStep0 = pLow;
                suStep0 = m.suOutput();
            } else if (step == 20) {
                pLowStep20 = pLow;
                suStep20 = m.suOutput();
            } else if (step == 100) {
                pLowStep100 = pLow;
                suStep100 = m.suOutput();
            } else if (step == 200) {
                pLowStep200 = pLow;
                suStep200 = m.suOutput();
            }
            finalPLow = pLow;
            finalSu = m.suOutput();
        }

        assertEquals(0.0, maxDmCond, 0.0, "no condensation may occur in any step while tank is full");
        assertEquals(initialMassKg, loopTotalMass(loop), 1e-9,
                "mass must be conserved with full condensate tank and no venting");
        assertTrue(suStep0 > 0.0, "piston should initially do work before backpressure builds");
        assertTrue(pLowStep20 > pLowStep0,
                "P_low must rise after backpressure builds: " + pLowStep0 + " -> " + pLowStep20);
        assertTrue(pLowStep100 > pLowStep20,
                "P_low must keep rising: " + pLowStep20 + " -> " + pLowStep100);
        assertTrue(pLowStep200 > pLowStep100,
                "P_low must keep rising: " + pLowStep100 + " -> " + pLowStep200);
        assertTrue(finalPLow > pLowStep200,
                "P_low must continue rising: " + pLowStep200 + " -> " + finalPLow);
        assertTrue(pLowStep100 > 100.0, "blocked condensation must create strong backpressure");
        assertTrue(suStep100 < suStep20, "SU_output must drop as P_low rises");
        assertTrue(suStep200 < suStep100, "SU_output must keep dropping");
        assertTrue(finalSu < suStep200, "SU_output must keep falling toward zero");
        assertTrue(finalSu < 1e-6, "SU_output must collapse toward 0 when condensation is blocked, got " + finalSu);
        assertTrue(finalSu < suStep20 * 1e-6, "SU_output must collapse relative to its transient peak");
    }

    @Test
    void waterCutoffTriggersDryBurnWithoutMassLoss() {
        SimParams params = SimParams.defaults();
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver(params);

        double[] capacities = {12.0};
        double[] stored = {capacities[0] * (125.0 - AMBIENT)};
        double[] envG = {0.4};
        double[] explicitHeat = {540.0 * DT};
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("dry-burn", 0, -1, -1, EVAP_PLATE_AREA, 0, false, 450.0,
                        SteamWorkRegime.NORMAL));
        SteamLoopState loop = new SteamLoopState(
                "dry-burn", 1L, 0L,
                0.0, 0.0, 0.2, 0.1, 100.0, 20.0,
                STEAM_CHAMBER_VOLUME, STEAM_CHAMBER_VOLUME, 0.0);
        List<SteamLoopState> loops = new ArrayList<>(List.of(loop));
        double massBefore = loopTotalMass(loop);

        double previousHotC = AMBIENT + stored[0] / capacities[0];
        double finalHotC = previousHotC;
        for (int step = 0; step < 20; step++) {
            SolverStepResult result = solver.stepComponent(DT, new ComponentInput(
                    params, capacities, stored, envG, explicitHeat,
                    List.of(), branches, loops));
            assertTrue(result.committed(), "dry-burn step " + step + " must commit");
            stored = result.roomStoredHeatAfter();
            LoopStepMetrics m = result.loopMetrics().get("dry-burn");

            assertEquals(0.0, m.dmEvap(), 0.0, "water cutoff must stop evaporation exactly");
            assertEquals(0.0, m.qEvap(), 0.0, "water cutoff must stop evaporative heat absorption exactly");
            assertEquals(0.0, loop.waterMassKg(), 0.0, "M_water must remain zero");
            assertEquals(massBefore, loopTotalMass(loop), 1e-12,
                    "total steam+water mass must stay constant during dry burn at step " + step);

            double hotC = result.roomEndTempC()[0];
            assertTrue(hotC > previousHotC,
                    "dry-burn room must keep heating: " + previousHotC + " -> " + hotC);
            previousHotC = hotC;
            finalHotC = hotC;
        }
        assertTrue(finalHotC > 150.0,
                "dry-burn hot room must climb past 150C, got " + finalHotC);
    }

    private static DualRoomSteady runDualRoom(int pipes) {
        SimParams params = SimParams.defaults();
        SteamParams sp = params.steamParams();
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver(params);
        SteamFluidPortController ports = new SteamFluidPortController();
        double thermalCapacity = params.heatCapacityPerVoxel() * 100.0;
        assertEquals(ROOM_CAPACITY, thermalCapacity, 1e-12);
        double[] capacities = {ROOM_CAPACITY, ROOM_CAPACITY};
        double[] stored = {0.0, 0.0};
        double[] envG = {WEST_ENV_G, EAST_ENV_G};
        List<ThermalEdge> edges = List.of(new ThermalEdge.DirectGrille(0, 1, LOUVER_OPENING));
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("demo-loop", 0, 1, 0, EVAP_PLATE_AREA, pipes, false, 450.0,
                        SteamWorkRegime.NORMAL));
        SteamLoopState loop = new SteamLoopState(
                "demo-loop", 1L, 0L,
                WATER_CHARGE_KG, 0.0, 0.0, 0.0, 0.0, 0.0,
                STEAM_CHAMBER_VOLUME, STEAM_CHAMBER_VOLUME, 0.0);
        List<SteamLoopState> loops = new ArrayList<>(List.of(loop));

        double westSum = 0.0, eastSum = 0.0, suSum = 0.0, pLowSum = 0.0, pHighSum = 0.0;
        double westMin = Double.POSITIVE_INFINITY, westMax = Double.NEGATIVE_INFINITY;
        double eastMin = Double.POSITIVE_INFINITY, eastMax = Double.NEGATIVE_INFINITY;
        double totalReturnedMb = 0.0;
        double maxHeatResid = 0.0;
        double maxMassResid = 0.0;
        int windowCount = 0;

        for (int step = 0; step < DUAL_ROOM_STEPS; step++) {
            SolverStepResult result = solver.stepComponent(DT, new ComponentInput(
                    params, capacities, stored, envG,
                    new double[]{FIREBOX_HEAT_POWER_U_PER_S * DT, 0.0},
                    edges, branches, loops));
            assertTrue(result.committed(), "dual-room step " + step + " must commit");
            maxHeatResid = Math.max(maxHeatResid, result.maxHeatResidualPerSec());
            maxMassResid = Math.max(maxMassResid, result.maxMassResidualKg());
            stored = result.roomStoredHeatAfter();

            // External Create fluid pipe return: drain condensate tank, then fill
            // evaporator water tank with exactly the same integer mB.
            int drainedMb = ports.drain(loop, loop.generation(), false, 1_000_000, true);
            if (drainedMb > 0) {
                int filledMb = ports.fill(loop, loop.generation(), false, drainedMb, true);
                assertEquals(drainedMb, filledMb, "external return fill must accept drained mB");
                totalReturnedMb += drainedMb;
            }

            if (step >= DUAL_ROOM_STEPS - STEADY_WINDOW) {
                double west = result.roomEndTempC()[0];
                double east = result.roomEndTempC()[1];
                LoopStepMetrics m = result.loopMetrics().get("demo-loop");
                westSum += west;
                eastSum += east;
                westMin = Math.min(westMin, west);
                westMax = Math.max(westMax, west);
                eastMin = Math.min(eastMin, east);
                eastMax = Math.max(eastMax, east);
                suSum += m.suOutput();
                pLowSum += loop.gaugePressureLowKpa(sp);
                pHighSum += loop.gaugePressureHighKpa(sp);
                windowCount++;
            }
        }
        return new DualRoomSteady(
                westSum / windowCount, westMin, westMax,
                eastSum / windowCount, eastMin, eastMax,
                suSum / windowCount, pLowSum / windowCount, pHighSum / windowCount,
                totalReturnedMb, loopTotalMass(loop), maxHeatResid, maxMassResid);
    }

    private static FixedTempSteady runFixedTemp(
            double hotTempC, double coldTempC, int pipes, double plateArea, double reliefSetpointKpa) {
        SimParams params = SimParams.defaults();
        SteamParams sp = params.steamParams();
        ComponentThermalSteamSolver solver = new ComponentThermalSteamSolver(params);
        SteamFluidPortController ports = new SteamFluidPortController();
        double[] capacities = {1.0e8, 1.0e8};
        double[] stored = {
                capacities[0] * (hotTempC - AMBIENT),
                capacities[1] * (coldTempC - AMBIENT)
        };
        double[] envG = {0.0, 0.0};
        List<SteamBranchSpec> branches = List.of(
                new SteamBranchSpec("fixed-temp", 0, 1, 0, plateArea, pipes, false, reliefSetpointKpa,
                        SteamWorkRegime.NORMAL));
        SteamLoopState loop = new SteamLoopState(
                "fixed-temp", 1L, 0L,
                WATER_CHARGE_KG, 0.0, 0.0, 0.0, 0.0, 0.0,
                STEAM_CHAMBER_VOLUME, STEAM_CHAMBER_VOLUME, 0.0);
        List<SteamLoopState> loops = new ArrayList<>(List.of(loop));

        double suSum = 0.0, pLowSum = 0.0, pHighSum = 0.0, hotSum = 0.0, coldSum = 0.0;
        double maxReliefU = 0.0;
        int n = 0;
        for (int step = 0; step < 2000; step++) {
            SolverStepResult result = solver.stepComponent(DT, new ComponentInput(
                    params, capacities, stored, envG,
                    new double[]{0.0, 0.0},
                    List.of(), branches, loops));
            assertTrue(result.committed(), "fixed-temp step " + step + " must commit");
            stored = result.roomStoredHeatAfter();
            LoopStepMetrics m = result.loopMetrics().get("fixed-temp");
            maxReliefU = Math.max(maxReliefU, m.qRelief());
            int drainedMb = ports.drain(loop, loop.generation(), false, 1_000_000, true);
            if (drainedMb > 0) {
                assertEquals(drainedMb, ports.fill(loop, loop.generation(), false, drainedMb, true));
            }
            if (step >= 1900) {
                suSum += m.suOutput();
                pLowSum += loop.gaugePressureLowKpa(sp);
                pHighSum += loop.gaugePressureHighKpa(sp);
                hotSum += result.roomEndTempC()[0];
                coldSum += result.roomEndTempC()[1];
                n++;
            }
        }
        double pHigh = pHighSum / n;
        double pLow = pLowSum / n;
        double endHot = hotSum / n;
        double endCold = coldSum / n;
        assertEquals(hotTempC, endHot, 0.05, "hot room must stay near fixed temperature");
        assertEquals(coldTempC, endCold, 0.05, "cold room must stay near fixed temperature");
        return new FixedTempSteady(coldTempC, pipes, pLow, pHigh - pLow, suSum / n, endHot, endCold,
                maxReliefU);
    }

    private static double loopTotalMass(SteamLoopState s) {
        return s.waterMassKg() + s.condensateMassKg() + s.highSteamMassKg() + s.lowSteamMassKg()
                + s.pendingReturnKg();
    }
}
