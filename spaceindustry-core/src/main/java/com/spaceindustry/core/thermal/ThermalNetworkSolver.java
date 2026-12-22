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
        int m = edges.size();
        if (n == 0) {
            return new StepResult(new double[0], new double[0], new double[0], new double[0], new double[0]);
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
            }
        }

        boolean[] ductLossActive = new boolean[n];
        Arrays.fill(ductLossActive, true);
        double[] x = new double[n];

        for (int iter = 0; iter <= n; iter++) {
            double[][] a = new double[n][n];
            double[] b = new double[n];
            for (int i = 0; i < n; i++) {
                a[i][i] = capacities[i] + dt * envConductance[i];
                b[i] = storedHeatBefore[i] + explicitHeatU[i];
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
            envLoss[i] = dt * envConductance[i] * x[i];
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
