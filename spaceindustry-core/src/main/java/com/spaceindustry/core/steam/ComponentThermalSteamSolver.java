package com.spaceindustry.core.steam;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.steam.SolverStepResult.LoopStepMetrics;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Connected-component coupled backward-Euler thermal-steam solver (T14).
 *
 * <p>Each active steam branch is coupled to its hot/cold room through a virtual
 * boundary at the loop saturation temperature. For each room the solver sums
 * active branch conductances {@code K_total = sum(k_evap * A_plate)} or
 * {@code sum(k_cond * N_pipes)} and feeds {@code dt * K_total} on the diagonal
 * and {@code dt * K_total * (T_sat - T_ambient)} on the right-hand side of
 * {@link ThermalNetworkSolver#solveWithVirtualBoundaries}. Branches are sorted
 * canonically by {@code loopId} before accumulation, so traversal order changes
 * produce identical state. Loop states are evolved from the step snapshot with
 * exact first-law enthalpy packets; on iteration/subsplitting budget exhaustion
 * the component commits zero and reports a solver fault.</p>
 *
 * <p>Room stored heat follows the existing {@link ThermalNetworkSolver}
 * convention: {@code storedHeat = capacity * (T_C - ambientTempC)}. Explicit
 * heat input is an energy packet over the supplied {@code dt}.</p>
 */
public final class ComponentThermalSteamSolver {
    private static final double NO_LOAD_IDLE_FLOW_FRACTION = 0.1;
    private static final double TOL_FLOW_U = 1e-7;
    private static final double TOL_LOSS_U = 1e-7;
    private static final double TOL_REF_TEMP_C = 1e-8;

    private static final int STATUS_OFF = 0;
    private static final int STATUS_ACTIVE = 1;
    private static final int STATUS_CLAMPED = 2;

    private final SimParams defaultParams;

    public ComponentThermalSteamSolver() {
        this(null);
    }

    public ComponentThermalSteamSolver(SimParams params) {
        this.defaultParams = params;
    }

    /**
     * Inputs for one coupled component step.
     *
     * <p>{@code storedHeatBefore} is in {@code U} relative to ambient (same
     * convention as {@link ThermalNetworkSolver}), {@code explicitHeatU} is an
     * energy packet over the step's {@code dt}. {@code loops} are mutated in
     * place only on a committed step; on solver fault they are untouched.</p>
     */
    public record ComponentInput(
            SimParams params,
            double[] roomCapacities,
            double[] storedHeatBefore,
            double[] envConductance,
            double[] explicitHeatU,
            List<ThermalEdge> edges,
            List<SteamBranchSpec> branches,
            List<SteamLoopState> loops
    ) {
    }

    public SolverStepResult stepComponent(double dt, ComponentInput input) {
        Objects.requireNonNull(input, "input");
        if (!(dt > 0.0) || Double.isNaN(dt) || Double.isInfinite(dt)) {
            throw new IllegalArgumentException("dt must be finite and > 0, got " + dt);
        }
        SimParams simParams = (input.params() != null) ? input.params() : defaultParams;
        if (simParams == null) {
            throw new IllegalArgumentException("ComponentInput.params must be provided");
        }
        SteamParams p = simParams.steamParams();
        double ambient = simParams.ambientTempC();

        double[] capacities = Objects.requireNonNull(input.roomCapacities(), "roomCapacities");
        int n = capacities.length;
        double[] storedBefore = Objects.requireNonNull(input.storedHeatBefore(), "storedHeatBefore");
        double[] envG = Objects.requireNonNull(input.envConductance(), "envConductance");
        double[] explicitHeat = Objects.requireNonNull(input.explicitHeatU(), "explicitHeatU");
        requireLength(storedBefore, n, "storedHeatBefore");
        requireLength(envG, n, "envConductance");
        requireLength(explicitHeat, n, "explicitHeatU");
        for (int i = 0; i < n; i++) {
            if (!(capacities[i] > 0.0) || Double.isNaN(capacities[i]) || Double.isInfinite(capacities[i])) {
                throw new IllegalArgumentException("room capacity must be finite and > 0 at " + i);
            }
            if (Double.isNaN(storedBefore[i]) || Double.isInfinite(storedBefore[i])) {
                throw new IllegalArgumentException("storedHeatBefore must be finite at " + i);
            }
            if (Double.isNaN(envG[i]) || Double.isInfinite(envG[i])) {
                throw new IllegalArgumentException("envConductance must be finite at " + i);
            }
            if (Double.isNaN(explicitHeat[i]) || Double.isInfinite(explicitHeat[i])) {
                throw new IllegalArgumentException("explicitHeatU must be finite at " + i);
            }
        }
        List<ThermalEdge> edges = (input.edges() != null) ? input.edges() : List.of();
        List<SteamBranchSpec> branches = Objects.requireNonNull(input.branches(), "branches");
        List<SteamLoopState> loops = Objects.requireNonNull(input.loops(), "loops");

        Map<String, SteamLoopState> inputInitial = new LinkedHashMap<>();
        for (SteamLoopState loop : loops) {
            Objects.requireNonNull(loop, "loop");
            if (inputInitial.put(loop.loopId(), loop.snapshot()) != null) {
                throw new IllegalArgumentException("duplicate loopId " + loop.loopId());
            }
        }
        Map<String, LoopAccumulator> accumulators = new LinkedHashMap<>();
        for (String loopId : inputInitial.keySet()) {
            accumulators.put(loopId, new LoopAccumulator());
        }

        List<BranchInfo> branchInfos = new ArrayList<>(branches.size());
        for (SteamBranchSpec spec : branches) {
            Objects.requireNonNull(spec, "branch");
            if (!inputInitial.containsKey(spec.loopId())) {
                throw new IllegalArgumentException("branch references unknown loopId " + spec.loopId());
            }
            checkRoomIndex(spec.hotRoomIdx(), n, "hotRoomIdx", spec.loopId());
            checkRoomIndex(spec.coldRoomIdx(), n, "coldRoomIdx", spec.loopId());
            checkRoomIndex(spec.pistonRoomIdx(), n, "pistonRoomIdx", spec.loopId());
            double kEvap = (spec.hotRoomIdx() >= 0) ? p.kEvap() * spec.plateArea() : 0.0;
            double kCond = (spec.coldRoomIdx() >= 0) ? p.kCond() * spec.condenserPipes() : 0.0;
            branchInfos.add(new BranchInfo(spec, kEvap, kCond));
        }
        branchInfos.sort(Comparator.comparing(bi -> bi.spec.loopId()));
        for (int i = 1; i < branchInfos.size(); i++) {
            if (branchInfos.get(i - 1).spec.loopId().equals(branchInfos.get(i).spec.loopId())) {
                throw new IllegalArgumentException("duplicate branch loopId " + branchInfos.get(i).spec.loopId());
            }
        }

        ThermalNetworkSolver thermal = new ThermalNetworkSolver(simParams);
        int maxIter = p.maxIter();
        int maxSubsplits = Math.max(0, p.maxSubsplits());

        int totalIterations = 0;
        AttemptOutcome base = attempt(
                dt, 1.0, capacities, storedBefore, envG, explicitHeat, edges,
                branchInfos, inputInitial, simParams, p, ambient, thermal, maxIter);
        totalIterations += base.iterations;
        if (base.success) {
            for (Map.Entry<String, LoopStepMetrics> entry : base.metrics.entrySet()) {
                LoopAccumulator acc = accumulators.get(entry.getKey());
                if (acc != null) {
                    acc.add(entry.getValue(), dt);
                }
            }
            commitLoops(loops, base.finalLoops);
            return buildSuccess(dt, true, totalIterations, 0, false,
                    base, inputInitial, storedBefore, explicitHeat, capacities, p, ambient, accumulators);
        }
        if (maxSubsplits == 0) {
            return buildFault(ambient, capacities, storedBefore, edges, inputInitial,
                    totalIterations, 0);
        }

        for (int level = 1; level <= maxSubsplits; level++) {
            int nSub = 1 << level;
            double dtSub = dt / nSub;
            double explicitScale = 1.0 / nSub;
            double[] currentStored = storedBefore.clone();
            Map<String, SteamLoopState> currentLoops = copySnapshots(inputInitial);
            double[] envAcc = new double[n];
            double[] ductAcc = new double[n];
            double[] edgeAcc = new double[edges.size()];
            accumulators = new LinkedHashMap<>();
            for (String loopId : inputInitial.keySet()) {
                accumulators.put(loopId, new LoopAccumulator());
            }
            boolean ok = true;
            int levelIterations = 0;
            for (int s = 0; s < nSub; s++) {
                AttemptOutcome sub = attempt(
                        dtSub, explicitScale, capacities, currentStored, envG, explicitHeat, edges,
                        branchInfos, currentLoops, simParams, p, ambient, thermal, maxIter);
                levelIterations += sub.iterations;
                if (!sub.success) {
                    ok = false;
                    break;
                }
                for (int i = 0; i < n; i++) {
                    envAcc[i] += sub.envLoss[i];
                    ductAcc[i] += sub.ductLoss[i];
                }
                for (int e = 0; e < edges.size(); e++) {
                    edgeAcc[e] += sub.edgeHeatAtoB[e];
                }
                for (Map.Entry<String, LoopStepMetrics> entry : sub.metrics.entrySet()) {
                    LoopAccumulator acc = accumulators.get(entry.getKey());
                    if (acc != null) {
                        acc.add(entry.getValue(), dtSub);
                    }
                }
                currentStored = sub.storedAfter;
                currentLoops = copySnapshots(sub.finalLoops);
            }
            totalIterations += levelIterations;
            if (ok) {
                AttemptOutcome combined = new AttemptOutcome(
                        true, levelIterations,
                        currentStored, subEndTemps(currentStored, capacities, ambient),
                        envAcc, ductAcc, edgeAcc, currentLoops, Map.of());
                commitLoops(loops, currentLoops);
                return buildSuccess(dt, true, totalIterations, level, false,
                        combined, inputInitial, storedBefore, explicitHeat, capacities, p, ambient, accumulators);
            }
        }
        return buildFault(ambient, capacities, storedBefore, edges, inputInitial,
                totalIterations, maxSubsplits);
    }

    private SolverStepResult buildSuccess(
            double originalDt,
            boolean committed,
            int iterationsUsed,
            int subsplitsUsed,
            boolean solverFault,
            AttemptOutcome outcome,
            Map<String, SteamLoopState> inputInitial,
            double[] originalStoredBefore,
            double[] originalExplicitHeat,
            double[] capacities,
            SteamParams p,
            double ambient,
            Map<String, LoopAccumulator> accumulators) {
        Map<String, LoopStepMetrics> metrics = new TreeMap<>();
        for (Map.Entry<String, LoopAccumulator> entry : accumulators.entrySet()) {
            metrics.put(entry.getKey(), entry.getValue().finish(originalDt, p.kSuPerU()));
        }
        double maxHeatResidualPerSec = 0.0;
        double maxMassResidualKg = 0.0;
        double plantDeltaEnergy = sum(outcome.storedAfter) - sum(originalStoredBefore);
        double plantRhs = sum(originalExplicitHeat) - sum(outcome.envLoss) - sum(outcome.ductLoss);
        double plantMassDelta = 0.0;
        double plantMassOut = 0.0;
        for (Map.Entry<String, SteamLoopState> entry : inputInitial.entrySet()) {
            String loopId = entry.getKey();
            SteamLoopState before = entry.getValue();
            SteamLoopState after = outcome.finalLoops.get(loopId);
            LoopStepMetrics m = metrics.get(loopId);
            double deltaU = (after.highSteamInternalU() + after.lowSteamInternalU())
                    - (before.highSteamInternalU() + before.lowSteamInternalU());
            double packets = m.qEvap() - m.wMech() - (m.qLossToRoom() + m.qLossEnv())
                    - m.qCond() - m.qRelief() - m.qOpenExhaust();
            double loopHeatResidual = Math.abs(deltaU - packets) / originalDt;
            if (loopHeatResidual > maxHeatResidualPerSec) {
                maxHeatResidualPerSec = loopHeatResidual;
            }
            plantDeltaEnergy += deltaU;
            plantRhs -= m.wMech() + m.qLossEnv() + m.qRelief() + m.qOpenExhaust();
            double massBefore = loopMass(before);
            double massAfter = loopMass(after);
            double expectedMassOut = m.dmRelief() + m.dmOpenExhaust();
            double loopMassResidual = Math.abs((massAfter - massBefore) + expectedMassOut);
            if (loopMassResidual > maxMassResidualKg) {
                maxMassResidualKg = loopMassResidual;
            }
            plantMassDelta += massAfter - massBefore;
            plantMassOut += expectedMassOut;
        }
        double plantHeatResidual = Math.abs(plantDeltaEnergy - plantRhs) / originalDt;
        if (plantHeatResidual > maxHeatResidualPerSec) {
            maxHeatResidualPerSec = plantHeatResidual;
        }
        double plantMassResidual = Math.abs(plantMassDelta + plantMassOut);
        if (plantMassResidual > maxMassResidualKg) {
            maxMassResidualKg = plantMassResidual;
        }
        return new SolverStepResult(
                committed, iterationsUsed, subsplitsUsed, solverFault,
                outcome.storedAfter, outcome.endTemp, outcome.envLoss, outcome.ductLoss,
                outcome.edgeHeatAtoB, metrics, maxHeatResidualPerSec, maxMassResidualKg);
    }

    private SolverStepResult buildFault(
            double ambient,
            double[] capacities,
            double[] storedBefore,
            List<ThermalEdge> edges,
            Map<String, SteamLoopState> inputInitial,
            int iterationsUsed,
            int subsplitsUsed) {
        int n = capacities.length;
        double[] storedAfter = storedBefore.clone();
        double[] endTemp = new double[n];
        for (int i = 0; i < n; i++) {
            endTemp[i] = ambient + storedAfter[i] / capacities[i];
        }
        Map<String, LoopStepMetrics> metrics = new TreeMap<>();
        for (String loopId : inputInitial.keySet()) {
            metrics.put(loopId, zeroMetrics());
        }
        return new SolverStepResult(
                false, iterationsUsed, subsplitsUsed, true,
                storedAfter, endTemp, new double[n], new double[n], new double[edges.size()],
                metrics, 0.0, 0.0);
    }

    private static void commitLoops(List<SteamLoopState> inputLoops, Map<String, SteamLoopState> finalLoops) {
        for (SteamLoopState loop : inputLoops) {
            SteamLoopState committed = finalLoops.get(loop.loopId());
            if (committed != null) {
                loop.restoreFrom(committed);
            }
        }
    }

    private static double[] subEndTemps(double[] storedAfter, double[] capacities, double ambient) {
        double[] temps = new double[storedAfter.length];
        for (int i = 0; i < temps.length; i++) {
            temps[i] = ambient + storedAfter[i] / capacities[i];
        }
        return temps;
    }

    private AttemptOutcome attempt(
            double dtSub,
            double explicitScale,
            double[] capacities,
            double[] storedBeforeCurrent,
            double[] envG,
            double[] explicitHeat,
            List<ThermalEdge> edges,
            List<BranchInfo> branches,
            Map<String, SteamLoopState> startLoops,
            SimParams simParams,
            SteamParams p,
            double ambient,
            ThermalNetworkSolver thermal,
            int maxIter) {
        int n = capacities.length;
        int nb = branches.size();
        double[] x0 = new double[n];
        for (int i = 0; i < n; i++) {
            x0[i] = storedBeforeCurrent[i] / capacities[i];
        }
        double[] yRefHigh = new double[nb];
        double[] yRefCond = new double[nb];
        BranchAssumption[] assumptions = new BranchAssumption[nb];
        for (int b = 0; b < nb; b++) {
            BranchInfo bi = branches.get(b);
            SteamLoopState initial = startLoops.get(bi.spec.loopId());
            yRefHigh[b] = (bi.kEvap > 0.0) ? (initial.tSatHighC(p) - ambient) : 0.0;
            yRefCond[b] = (bi.kCond > 0.0) ? (initial.tCondSatLowC(p) - ambient) : 0.0;
            double xHot0 = (bi.spec.hotRoomIdx() >= 0) ? x0[bi.spec.hotRoomIdx()] : 0.0;
            double xCold0 = (bi.spec.coldRoomIdx() >= 0) ? x0[bi.spec.coldRoomIdx()] : 0.0;
            double rawEvap0 = (bi.kEvap > 0.0) ? dtSub * bi.kEvap * (xHot0 - yRefHigh[b]) : 0.0;
            double capEvapMass = initial.waterMassKg() * p.latentHeatHfg();
            double qe0 = clamp(rawEvap0, 0.0, capEvapMass);
            SimResult initSim = simulateLoop(p, dtSub, ambient, bi, initial, xHot0, xCold0,
                    yRefHigh[b], yRefCond[b], qe0, 0.0);
            assumptions[b] = new BranchAssumption();
            fillAssumption(assumptions[b], initSim, bi, initial, p);
        }

        for (int iter = 1; iter <= maxIter; iter++) {
            double[] adjustedExplicit = new double[n];
            for (int i = 0; i < n; i++) {
                adjustedExplicit[i] = explicitHeat[i] * explicitScale;
            }
            double[] virtualG = new double[n];
            double[] virtualRhs = new double[n];
            for (int b = 0; b < nb; b++) {
                BranchInfo bi = branches.get(b);
                BranchAssumption assume = assumptions[b];
                SteamBranchSpec spec = bi.spec;
                if (spec.hotRoomIdx() >= 0 && bi.kEvap > 0.0) {
                    if (assume.evapStatus == STATUS_ACTIVE) {
                        virtualG[spec.hotRoomIdx()] += bi.kEvap;
                        virtualRhs[spec.hotRoomIdx()] += bi.kEvap * yRefHigh[b];
                    } else if (assume.evapStatus == STATUS_CLAMPED) {
                        adjustedExplicit[spec.hotRoomIdx()] -= assume.evapCapFlow;
                    }
                }
                if (spec.coldRoomIdx() >= 0 && bi.kCond > 0.0) {
                    if (assume.condStatus == STATUS_ACTIVE) {
                        virtualG[spec.coldRoomIdx()] += bi.kCond;
                        virtualRhs[spec.coldRoomIdx()] += bi.kCond * yRefCond[b];
                    } else if (assume.condStatus == STATUS_CLAMPED) {
                        adjustedExplicit[spec.coldRoomIdx()] += assume.condCapFlow;
                    }
                }
                if (spec.pistonRoomIdx() >= 0) {
                    adjustedExplicit[spec.pistonRoomIdx()] += assume.qLossTotal;
                }
            }
            double[] virtualRefDeltaT = new double[n];
            for (int i = 0; i < n; i++) {
                virtualRefDeltaT[i] = (virtualG[i] > 0.0) ? (virtualRhs[i] / virtualG[i]) : 0.0;
            }
            ThermalNetworkSolver.StepResult sr = thermal.solveWithVirtualBoundaries(
                    dtSub, capacities, storedBeforeCurrent, envG, adjustedExplicit,
                    virtualG, virtualRefDeltaT, edges);
            double[] xEnd = new double[n];
            for (int i = 0; i < n; i++) {
                xEnd[i] = sr.endTempC()[i] - ambient;
            }
            double[] qeSolve = new double[nb];
            double[] qcSolve = new double[nb];
            SimResult[] sims = new SimResult[nb];
            for (int b = 0; b < nb; b++) {
                BranchInfo bi = branches.get(b);
                BranchAssumption assume = assumptions[b];
                SteamBranchSpec spec = bi.spec;
                double xHot = (spec.hotRoomIdx() >= 0) ? xEnd[spec.hotRoomIdx()] : 0.0;
                double xCold = (spec.coldRoomIdx() >= 0) ? xEnd[spec.coldRoomIdx()] : 0.0;
                if (assume.evapStatus == STATUS_ACTIVE) {
                    qeSolve[b] = dtSub * bi.kEvap * (xHot - yRefHigh[b]);
                } else if (assume.evapStatus == STATUS_CLAMPED) {
                    qeSolve[b] = assume.evapCapFlow;
                } else {
                    qeSolve[b] = 0.0;
                }
                if (assume.condStatus == STATUS_ACTIVE) {
                    qcSolve[b] = dtSub * bi.kCond * (yRefCond[b] - xCold);
                } else if (assume.condStatus == STATUS_CLAMPED) {
                    qcSolve[b] = assume.condCapFlow;
                } else {
                    qcSolve[b] = 0.0;
                }
                sims[b] = simulateLoop(p, dtSub, ambient, bi, startLoops.get(spec.loopId()),
                        xHot, xCold, yRefHigh[b], yRefCond[b], qeSolve[b], qcSolve[b]);
            }

            boolean converged = true;
            for (int b = 0; b < nb; b++) {
                BranchInfo bi = branches.get(b);
                SimResult sim = sims[b];
                BranchAssumption assume = assumptions[b];
                if (Math.abs(qeSolve[b] - sim.naturalEvapFlow) > TOL_FLOW_U) {
                    converged = false;
                }
                if (Math.abs(sim.qeApplied - qeSolve[b]) > TOL_FLOW_U) {
                    converged = false;
                }
                if (Math.abs(qcSolve[b] - sim.naturalCondFlow) > TOL_FLOW_U) {
                    converged = false;
                }
                if (Math.abs(sim.qcPacket - qcSolve[b]) > TOL_FLOW_U) {
                    converged = false;
                }
                if (Math.abs(assume.qLossTotal - sim.qLossTotal) > TOL_LOSS_U) {
                    converged = false;
                }
                if (bi.kEvap > 0.0 && Math.abs(yRefHigh[b] - sim.candRefHigh) > TOL_REF_TEMP_C) {
                    converged = false;
                }
                if (bi.kCond > 0.0 && Math.abs(yRefCond[b] - sim.candRefCond) > TOL_REF_TEMP_C) {
                    converged = false;
                }
            }
            if (converged) {
                return finishAttempt(explicitScale, capacities, storedBeforeCurrent,
                        explicitHeat, edges, branches, startLoops, ambient, sr, sims, iter);
            }
            for (int b = 0; b < nb; b++) {
                BranchInfo bi = branches.get(b);
                SimResult sim = sims[b];
                fillAssumption(assumptions[b], sim, bi, startLoops.get(bi.spec.loopId()), p);
                yRefHigh[b] = sim.candRefHigh;
                yRefCond[b] = sim.candRefCond;
            }
        }
        return new AttemptOutcome(false, Math.max(0, maxIter), null, null, null, null, null, null, Map.of());
    }

    private AttemptOutcome finishAttempt(
            double explicitScale,
            double[] capacities,
            double[] storedBeforeCurrent,
            double[] explicitHeat,
            List<ThermalEdge> edges,
            List<BranchInfo> branches,
            Map<String, SteamLoopState> startLoops,
            double ambient,
            ThermalNetworkSolver.StepResult sr,
            SimResult[] sims,
            int iterations) {
        int n = capacities.length;
        double[] storedAfter = storedBeforeCurrent.clone();
        for (int i = 0; i < n; i++) {
            storedAfter[i] += explicitHeat[i] * explicitScale - sr.envHeatLoss()[i] - sr.ductHeatLoss()[i];
        }
        for (int e = 0; e < edges.size(); e++) {
            ThermalEdge edge = edges.get(e);
            int ia = edge.roomA();
            int ib = edge.roomB();
            if (ia < 0 || ib < 0 || ia >= n || ib >= n || ia == ib) {
                continue;
            }
            double h = sr.edgeHeatAtoB()[e];
            storedAfter[ia] -= h;
            storedAfter[ib] += h;
        }
        Map<String, SteamLoopState> finalLoops = new LinkedHashMap<>(startLoops);
        Map<String, LoopStepMetrics> metrics = new LinkedHashMap<>();
        for (int b = 0; b < branches.size(); b++) {
            SteamBranchSpec spec = branches.get(b).spec;
            SimResult sim = sims[b];
            LoopStepMetrics m = sim.metrics;
            if (spec.pistonRoomIdx() >= 0) {
                storedAfter[spec.pistonRoomIdx()] += m.qLossToRoom();
            }
            if (spec.hotRoomIdx() >= 0) {
                storedAfter[spec.hotRoomIdx()] -= m.qEvap();
            }
            if (spec.coldRoomIdx() >= 0) {
                storedAfter[spec.coldRoomIdx()] += m.qCond();
            }
            finalLoops.put(spec.loopId(), sim.state);
            metrics.put(spec.loopId(), m);
        }
        double[] endTemp = new double[n];
        for (int i = 0; i < n; i++) {
            endTemp[i] = ambient + storedAfter[i] / capacities[i];
        }
        return new AttemptOutcome(
                true, iterations, storedAfter, endTemp,
                sr.envHeatLoss().clone(), sr.ductHeatLoss().clone(), sr.edgeHeatAtoB().clone(),
                finalLoops, metrics);
    }

    private SimResult simulateLoop(
            SteamParams p,
            double dtSub,
            double ambient,
            BranchInfo bi,
            SteamLoopState initial,
            double xHot,
            double xCold,
            double yRefHigh,
            double yRefCond,
            double qeSolve,
            double qcSolve) {
        SteamBranchSpec spec = bi.spec;
        double hfg = p.latentHeatHfg();
        double water0 = initial.waterMassKg();
        double cond0 = initial.condensateMassKg();
        double highM0 = initial.highSteamMassKg();
        double lowM0 = initial.lowSteamMassKg();
        double highU0 = initial.highSteamInternalU();
        double lowU0 = initial.lowSteamInternalU();
        double vh = initial.highChamberVolume();
        double vl = initial.lowChamberVolume();

        // 1. Evaporation from hot room.
        double capEvapMass = water0 * hfg;
        double rawEvap = (bi.kEvap > 0.0) ? dtSub * bi.kEvap * (xHot - yRefHigh) : 0.0;
        double naturalEvapFlow = clamp(rawEvap, 0.0, capEvapMass);
        double qeApplied = (bi.kEvap > 0.0) ? clamp(qeSolve, 0.0, capEvapMass) : 0.0;
        double dmEvap = 0.0;
        if (qeApplied > 0.0 && water0 > 0.0 && hfg > 0.0) {
            dmEvap = Math.min(qeApplied / hfg, water0);
            if (dmEvap < 0.0) {
                dmEvap = 0.0;
            }
        }
        double waterAfter = water0 - dmEvap;
        if (waterAfter < 0.0) {
            waterAfter = 0.0;
        }
        double highM1 = highM0 + dmEvap;
        double highU1 = highU0 + qeApplied;

        // 2. Piston work and dissipation.
        double pHigh = SteamLoopState.computeGaugePressureKpa(p, highM1, highU1, vh);
        double pLow = SteamLoopState.computeGaugePressureKpa(p, lowM0, lowU0, vl);
        double deltaP = Math.max(pHigh - pLow, 0.0);
        double hHigh = (highM1 > 0.0) ? (highU1 / highM1) : 0.0;
        double dmWorkRaw = p.dPiston() * deltaP * dtSub;
        SteamWorkRegime regime = spec.regime();
        double dmWork;
        double rpmTarget;
        switch (regime) {
            case NORMAL -> {
                dmWork = Math.min(dmWorkRaw, highM1);
                double rpmRaw = p.kRpm() * Math.sqrt(deltaP / p.pRatedKpa());
                rpmTarget = clamp(rpmRaw, 0.0, p.rpmMax());
            }
            case OVERLOAD_STALL -> {
                dmWork = Math.min(dmWorkRaw, highM1);
                rpmTarget = 0.0;
            }
            case NO_LOAD -> {
                // Unloaded idle: low-leak throughput maintaining full target speed without net work.
                dmWork = Math.min(NO_LOAD_IDLE_FLOW_FRACTION * dmWorkRaw, highM1);
                rpmTarget = p.rpmMax();
            }
            case BACK_DRIVEN -> {
                dmWork = 0.0;
                rpmTarget = 0.0;
            }
            default -> {
                dmWork = 0.0;
                rpmTarget = 0.0;
            }
        }
        if (dmWork < 0.0) {
            dmWork = 0.0;
        }
        double eIn = 0.0;
        if (dmWork > 0.0 && highM1 > 0.0) {
            if (dmWork >= highM1) {
                dmWork = highM1;
                eIn = highU1;
            } else {
                eIn = dmWork * hHigh;
            }
        }
        double wMech = 0.0;
        double qLoss = 0.0;
        if (regime == SteamWorkRegime.NORMAL) {
            double pAbsHigh = p.pAtmKpa() + pHigh;
            double pAbsLow = p.pAtmKpa() + pLow;
            double frac = (pAbsHigh > 0.0) ? (1.0 - pAbsLow / pAbsHigh) : 0.0;
            frac = clamp(frac, 0.0, 1.0);
            double dhEff = hfg * frac;
            wMech = Math.max(0.0, Math.min(p.etaMech() * dmWork * dhEff, eIn * p.etaCap()));
            qLoss = p.etaLoss() * eIn;
        } else if (regime == SteamWorkRegime.OVERLOAD_STALL || regime == SteamWorkRegime.NO_LOAD) {
            wMech = 0.0;
            qLoss = p.etaLoss() * eIn;
        } else {
            // BACK_DRIVEN: one-way clutch blocks reverse power extraction.
            wMech = 0.0;
            qLoss = 0.0;
        }
        if (wMech + qLoss > eIn) {
            if (eIn > 0.0) {
                double scale = eIn / (wMech + qLoss);
                wMech *= scale;
                qLoss *= scale;
            } else {
                wMech = 0.0;
                qLoss = 0.0;
            }
        }
        double lowGain = eIn - wMech - qLoss;
        if (lowGain < 0.0) {
            lowGain = 0.0;
        }
        double highM2;
        double highU2;
        if (dmWork >= highM1 && highM1 > 0.0 && dmWork > 0.0) {
            highM2 = 0.0;
            highU2 = 0.0;
        } else {
            highM2 = highM1 - dmWork;
            highU2 = highU1 - eIn;
            if (highM2 < 0.0) {
                highM2 = 0.0;
            }
            if (highU2 < 0.0) {
                highU2 = 0.0;
            }
        }
        double lowM1 = lowM0 + dmWork;
        double lowU1 = lowU0 + lowGain;

        // 3. Condensation into cold room and condensate tank.
        double hLow = (lowM1 > 0.0) ? (lowU1 / lowM1) : 0.0;
        double condCapFree = 0.0;
        if (spec.condenserPipes() > 0 && spec.coldRoomIdx() >= 0) {
            condCapFree = Math.max(spec.condenserPipes() * p.condCapKgPerPipe() - cond0, 0.0);
        }
        double capCondU = 0.0;
        if (hLow > 0.0 && lowM1 > 0.0 && condCapFree > 0.0) {
            capCondU = Math.min(lowU1, hLow * Math.min(lowM1, condCapFree));
        }
        double rawCond = (bi.kCond > 0.0) ? dtSub * bi.kCond * (yRefCond - xCold) : 0.0;
        double naturalCondFlow = clamp(rawCond, 0.0, capCondU);
        double qcDesired = (bi.kCond > 0.0) ? clamp(qcSolve, 0.0, capCondU) : 0.0;
        double dmCond = 0.0;
        double qcPacket = 0.0;
        if (qcDesired > 0.0 && hLow > 0.0 && lowM1 > 0.0 && condCapFree > 0.0) {
            double dm = Math.min(qcDesired / hLow, Math.min(lowM1, condCapFree));
            if (dm < 0.0) {
                dm = 0.0;
            }
            if (dm >= lowM1) {
                dmCond = lowM1;
                qcPacket = lowU1;
            } else {
                dmCond = dm;
                qcPacket = dmCond * hLow;
            }
        }
        double lowM2 = lowM1 - dmCond;
        if (lowM2 < 0.0) {
            lowM2 = 0.0;
        }
        double lowU2 = lowU1 - qcPacket;
        if (lowU2 < 0.0) {
            lowU2 = 0.0;
        }
        double condAfter = cond0 + dmCond;

        // 4. Over-pressure relief valve and open exhaust.
        double reliefSetpoint = (spec.reliefSetpointKpa() > 0.0)
                ? spec.reliefSetpointKpa() : p.pReliefDefaultKpa();
        double pHighAfterWork = SteamLoopState.computeGaugePressureKpa(p, highM2, highU2, vh);
        double dmRelief = 0.0;
        double qRelief = 0.0;
        double highM3 = highM2;
        double highU3 = highU2;
        if (pHighAfterWork > reliefSetpoint && highM2 > 0.0) {
            double dmCandidate = p.reliefCoeff() * (pHighAfterWork - reliefSetpoint) * dtSub;
            if (dmCandidate > 0.0) {
                if (dmCandidate >= highM2) {
                    dmRelief = highM2;
                    qRelief = highU2;
                    highM3 = 0.0;
                    highU3 = 0.0;
                } else {
                    dmRelief = dmCandidate;
                    double hNow = highU2 / highM2;
                    qRelief = dmRelief * hNow;
                    highM3 = highM2 - dmRelief;
                    highU3 = highU2 - qRelief;
                    if (highU3 < 0.0) {
                        highU3 = 0.0;
                    }
                }
            }
        }
        double dmOpen = 0.0;
        double qOpen = 0.0;
        double lowM3 = lowM2;
        double lowU3 = lowU2;
        if (spec.openExhaust() && lowM2 > 0.0) {
            double pLowAfterCond = SteamLoopState.computeGaugePressureKpa(p, lowM2, lowU2, vl);
            if (pLowAfterCond > 0.0) {
                double dmCandidate = p.openExhaustCoeff() * pLowAfterCond * dtSub;
                if (dmCandidate > 0.0) {
                    if (dmCandidate >= lowM2) {
                        dmOpen = lowM2;
                        qOpen = lowU2;
                        lowM3 = 0.0;
                        lowU3 = 0.0;
                    } else {
                        dmOpen = dmCandidate;
                        double hNow = lowU2 / lowM2;
                        qOpen = dmOpen * hNow;
                        lowM3 = lowM2 - dmOpen;
                        lowU3 = lowU2 - qOpen;
                        if (lowU3 < 0.0) {
                            lowU3 = 0.0;
                        }
                    }
                }
            }
        }

        SteamLoopState state = new SteamLoopState(
                spec.loopId(), initial.generation(), initial.lastCommitNonce(),
                waterAfter, condAfter, highM3, lowM3, highU3, lowU3,
                vh, vl, initial.pendingReturnKg());
        double candRefHigh = state.tSatHighC(p) - ambient;
        double candRefCond = state.tCondSatLowC(p) - ambient;
        double suOutput = (wMech / dtSub) * p.kSuPerU();
        double baseCapacity = SteamLoopState.computeBaseCapacity(suOutput, rpmTarget);
        double qLossToRoom = (spec.pistonRoomIdx() >= 0) ? qLoss : 0.0;
        double qLossEnv = (spec.pistonRoomIdx() >= 0) ? 0.0 : qLoss;
        LoopStepMetrics metrics = new LoopStepMetrics(
                qeApplied, qcPacket, wMech, qLossToRoom, qLossEnv, qRelief, qOpen,
                dmEvap, dmWork, dmCond, dmRelief, dmOpen,
                suOutput, rpmTarget, baseCapacity);
        return new SimResult(
                state, metrics, qLoss, capCondU, naturalEvapFlow, naturalCondFlow,
                qeApplied, qcPacket, candRefHigh, candRefCond, rawEvap, rawCond);
    }

    private static void fillAssumption(
            BranchAssumption assume, SimResult sim, BranchInfo bi, SteamLoopState initial, SteamParams p) {
        double capEvapMass = initial.waterMassKg() * p.latentHeatHfg();
        if (bi.kEvap <= 0.0 || capEvapMass <= 0.0 || sim.rawEvap <= 0.0) {
            assume.evapStatus = STATUS_OFF;
            assume.evapCapFlow = 0.0;
        } else if (sim.rawEvap >= capEvapMass) {
            assume.evapStatus = STATUS_CLAMPED;
            assume.evapCapFlow = capEvapMass;
        } else {
            assume.evapStatus = STATUS_ACTIVE;
            assume.evapCapFlow = 0.0;
        }
        if (bi.kCond <= 0.0 || sim.capCondU <= 0.0 || sim.rawCond <= 0.0) {
            assume.condStatus = STATUS_OFF;
            assume.condCapFlow = 0.0;
        } else if (sim.rawCond >= sim.capCondU) {
            assume.condStatus = STATUS_CLAMPED;
            assume.condCapFlow = sim.capCondU;
        } else {
            assume.condStatus = STATUS_ACTIVE;
            assume.condCapFlow = 0.0;
        }
        assume.qLossTotal = sim.qLossTotal;
    }

    private static LoopStepMetrics zeroMetrics() {
        return new LoopStepMetrics(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0);
    }

    private static Map<String, SteamLoopState> copySnapshots(Map<String, SteamLoopState> source) {
        Map<String, SteamLoopState> copy = new LinkedHashMap<>();
        for (Map.Entry<String, SteamLoopState> entry : source.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().snapshot());
        }
        return copy;
    }

    private static void requireLength(double[] array, int expected, String name) {
        if (array.length != expected) {
            throw new IllegalArgumentException(name + " length " + array.length + " != " + expected);
        }
    }

    private static void checkRoomIndex(int roomIdx, int n, String name, String loopId) {
        if (roomIdx < -1 || roomIdx >= n) {
            throw new IllegalArgumentException(
                    name + " out of range for loop " + loopId + ": " + roomIdx + " (rooms=" + n + ")");
        }
    }

    private static double loopMass(SteamLoopState s) {
        return s.waterMassKg() + s.condensateMassKg() + s.highSteamMassKg() + s.lowSteamMassKg();
    }

    private static double sum(double[] values) {
        double total = 0.0;
        for (double value : values) {
            total += value;
        }
        return total;
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        if (value < min) {
            return min;
        }
        return Math.min(value, max);
    }

    private static final class BranchInfo {
        final SteamBranchSpec spec;
        final double kEvap;
        final double kCond;

        BranchInfo(SteamBranchSpec spec, double kEvap, double kCond) {
            this.spec = spec;
            this.kEvap = kEvap;
            this.kCond = kCond;
        }
    }

    private static final class BranchAssumption {
        int evapStatus = STATUS_OFF;
        double evapCapFlow = 0.0;
        int condStatus = STATUS_OFF;
        double condCapFlow = 0.0;
        double qLossTotal = 0.0;
    }

    private static final class SimResult {
        final SteamLoopState state;
        final LoopStepMetrics metrics;
        final double qLossTotal;
        final double capCondU;
        final double naturalEvapFlow;
        final double naturalCondFlow;
        final double qeApplied;
        final double qcPacket;
        final double candRefHigh;
        final double candRefCond;
        final double rawEvap;
        final double rawCond;

        SimResult(
                SteamLoopState state,
                LoopStepMetrics metrics,
                double qLossTotal,
                double capCondU,
                double naturalEvapFlow,
                double naturalCondFlow,
                double qeApplied,
                double qcPacket,
                double candRefHigh,
                double candRefCond,
                double rawEvap,
                double rawCond) {
            this.state = state;
            this.metrics = metrics;
            this.qLossTotal = qLossTotal;
            this.capCondU = capCondU;
            this.naturalEvapFlow = naturalEvapFlow;
            this.naturalCondFlow = naturalCondFlow;
            this.qeApplied = qeApplied;
            this.qcPacket = qcPacket;
            this.candRefHigh = candRefHigh;
            this.candRefCond = candRefCond;
            this.rawEvap = rawEvap;
            this.rawCond = rawCond;
        }
    }

    private static final class AttemptOutcome {
        final boolean success;
        final int iterations;
        final double[] storedAfter;
        final double[] endTemp;
        final double[] envLoss;
        final double[] ductLoss;
        final double[] edgeHeatAtoB;
        final Map<String, SteamLoopState> finalLoops;
        final Map<String, LoopStepMetrics> metrics;

        AttemptOutcome(
                boolean success,
                int iterations,
                double[] storedAfter,
                double[] endTemp,
                double[] envLoss,
                double[] ductLoss,
                double[] edgeHeatAtoB,
                Map<String, SteamLoopState> finalLoops,
                Map<String, LoopStepMetrics> metrics) {
            this.success = success;
            this.iterations = iterations;
            this.storedAfter = storedAfter;
            this.endTemp = endTemp;
            this.envLoss = envLoss;
            this.ductLoss = ductLoss;
            this.edgeHeatAtoB = edgeHeatAtoB;
            this.finalLoops = finalLoops;
            this.metrics = metrics;
        }
    }

    private static final class LoopAccumulator {
        double qEvap;
        double qCond;
        double wMech;
        double qLossToRoom;
        double qLossEnv;
        double qRelief;
        double qOpenExhaust;
        double dmEvap;
        double dmWork;
        double dmCond;
        double dmRelief;
        double dmOpenExhaust;
        double rpmTargetWeightedSum;
        double rpmTargetTimeWeight;

        void add(LoopStepMetrics m, double stepDt) {
            qEvap += m.qEvap();
            qCond += m.qCond();
            wMech += m.wMech();
            qLossToRoom += m.qLossToRoom();
            qLossEnv += m.qLossEnv();
            qRelief += m.qRelief();
            qOpenExhaust += m.qOpenExhaust();
            dmEvap += m.dmEvap();
            dmWork += m.dmWork();
            dmCond += m.dmCond();
            dmRelief += m.dmRelief();
            dmOpenExhaust += m.dmOpenExhaust();
            if (stepDt > 0.0 && Double.isFinite(stepDt)) {
                rpmTargetWeightedSum += m.rpmTarget() * stepDt;
                rpmTargetTimeWeight += stepDt;
            }
        }

        LoopStepMetrics finish(double originalDt, double kSuPerU) {
            double suOutput = (wMech / originalDt) * kSuPerU;
            // F-4/O3: rpmTarget is the time-weighted average over all accepted
            // (sub)steps so it stays rate-consistent with suOutput instead of
            // only reflecting the final substep.
            double rpmTarget = (rpmTargetTimeWeight > 0.0)
                    ? (rpmTargetWeightedSum / rpmTargetTimeWeight)
                    : 0.0;
            double baseCapacity = SteamLoopState.computeBaseCapacity(suOutput, rpmTarget);
            return new LoopStepMetrics(
                    qEvap, qCond, wMech, qLossToRoom, qLossEnv, qRelief, qOpenExhaust,
                    dmEvap, dmWork, dmCond, dmRelief, dmOpenExhaust,
                    suOutput, rpmTarget, baseCapacity);
        }
    }
}
