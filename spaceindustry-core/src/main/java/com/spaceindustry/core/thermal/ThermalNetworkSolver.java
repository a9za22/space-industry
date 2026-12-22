package com.spaceindustry.core.thermal;

import com.spaceindustry.core.config.SimParams;

import java.util.Arrays;
import java.util.List;

/**
 * Implicit backward-Euler solver for arbitrary N-room thermal networks (Demo v0.4 §6.2 & §6.3).
 */
public final class ThermalNetworkSolver {
    private final SimParams params;

    public ThermalNetworkSolver(SimParams params) {
        this.params = params;
    }

    public record StepResult(
            double[] storedHeatAfter,
            double[] envHeatLoss,
            double[] ductHeatLoss,
            double[] edgeHeatAtoB,
            double[] endTempC
    ) {
    }

    public StepResult step(
            double dt,
            double[] capacities,
            double[] storedHeatBefore,
            double[] envConductance,
            double[] explicitHeatU,
            List<ThermalEdge> edges
    ) {
        int n = capacities.length;
        return solveWithVirtualBoundaries(
                dt, capacities, storedHeatBefore, envConductance, explicitHeatU,
                new double[n], new double[n], edges);
    }

    /**
     * Backward-Euler solve with optional virtual temperature boundaries attached
     * to rooms (used by the coupled thermal-steam component solver). Each room
     * {@code i} receives a virtual conductance {@code virtualG[i]} tied to a
     * reference offset {@code virtualRefDeltaT[i] = T_ref - T_ambient}, adding
     * {@code dt * virtualG[i]} to the diagonal and
     * {@code dt * virtualG[i] * virtualRefDeltaT[i]} to the right-hand side.
     * Passing null or zero arrays is equivalent to the legacy {@link #step}.
     */
    public StepResult solveWithVirtualBoundaries(
            double dt,
            double[] capacities,
            double[] storedBefore,
            double[] envG,
            double[] explicitQ,
            double[] virtualG,
            double[] virtualRefDeltaT,
            List<ThermalEdge> edges
    ) {
        int n = capacities.length;
        int m = edges.size();
        if (n == 0) {
            return new StepResult(new double[0], new double[0], new double[0], new double[0], new double[0]);
        }
        if (virtualG != null && virtualG.length != n) {
            throw new IllegalArgumentException("virtualG length " + virtualG.length + " != " + n);
        }
        if (virtualRefDeltaT != null && virtualRefDeltaT.length != n) {
            throw new IllegalArgumentException("virtualRefDeltaT length " + virtualRefDeltaT.length + " != " + n);
        }

        double[] edgeG = new double[m];
        double[] edgeLossCoeff = new double[m];
        for (int e = 0; e < m; e++) {
            ThermalEdge edge = edges.get(e);
            switch (edge) {
                case ThermalEdge.DirectGrille g -> edgeG[e] = params.grilleConductanceFull() * g.opening();
                case ThermalEdge.OpenSharedDoor d -> edgeG[e] = params.openDoorExtraConductance() * d.doorCount();
                case ThermalEdge.DuctLink dl -> {
                    double u = dl.effectiveOpening(params.ductMaxLength());
                    if (u > 0.0) {
                        edgeG[e] = (params.grilleConductanceFull() * u) / (1.0 + params.ductLengthFactor() * dl.length());
                        edgeLossCoeff[e] = 0.5 * u * dl.totalShellConductanceK();
                    }
                }
                case ThermalEdge.ConductivePlate plate -> edgeG[e] = plate.conductance();
            }
        }

        boolean[] ductLossActive = new boolean[n];
        Arrays.fill(ductLossActive, true);
        double[] x = new double[n];

        for (int iter = 0; iter <= n; iter++) {
            double[][] a = new double[n][n];
            double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                double vg = (virtualG != null) ? virtualG[i] : 0.0;
                double vref = (virtualRefDeltaT != null) ? virtualRefDeltaT[i] : 0.0;
                a[i][i] = capacities[i] + dt * envG[i] + dt * vg;
                b[i] = storedBefore[i] + explicitQ[i] + dt * vg * vref;
            }
            for (int e = 0; e < m; e++) {
                ThermalEdge edge = edges.get(e);
                int ia = edge.roomA();
                int ib = edge.roomB();
                if (ia < 0 || ib < 0 || ia >= n || ib >= n || ia == ib) {
                    continue;
                }
                double bg = dt * edgeG[e];
                if (bg > 0.0) {
                    a[ia][ia] += bg;
                    a[ib][ib] += bg;
                    a[ia][ib] -= bg;
                    a[ib][ia] -= bg;
                }
                double lk = dt * edgeLossCoeff[e];
                if (lk > 0.0) {
                    if (ductLossActive[ia]) {
                        a[ia][ia] += lk;
                    }
                    if (ductLossActive[ib]) {
                        a[ib][ib] += lk;
                    }
                }
            }
            x = LinearSolver.solve(a, b);
            boolean changed = false;
            for (int i = 0; i < n; i++) {
                if (ductLossActive[i] && x[i] < 0.0) {
                    ductLossActive[i] = false;
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }

        double[] storedAfter = new double[n];
        double[] envLoss = new double[n];
        double[] ductLoss = new double[n];
        double[] endTemp = new double[n];
        for (int i = 0; i < n; i++) {
            storedAfter[i] = capacities[i] * x[i];
            envLoss[i] = dt * envG[i] * x[i];
            endTemp[i] = params.ambientTempC() + x[i];
        }

        double[] edgeHeatAtoB = new double[m];
        for (int e = 0; e < m; e++) {
            ThermalEdge edge = edges.get(e);
            int ia = edge.roomA();
            int ib = edge.roomB();
            if (ia < 0 || ib < 0 || ia >= n || ib >= n || ia == ib) {
                continue;
            }
            edgeHeatAtoB[e] = dt * edgeG[e] * (x[ia] - x[ib]);
            double lk = dt * edgeLossCoeff[e];
            if (lk > 0.0) {
                if (ductLossActive[ia]) {
                    ductLoss[ia] += lk * x[ia];
                }
                if (ductLossActive[ib]) {
                    ductLoss[ib] += lk * x[ib];
                }
            }
        }

        return new StepResult(storedAfter, envLoss, ductLoss, edgeHeatAtoB, endTemp);
    }
}
