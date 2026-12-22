package com.spaceindustry.core;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.DuctScanResult;
import com.spaceindustry.core.spatial.DuctScanner;
import com.spaceindustry.core.thermal.ThermalEdge;
import com.spaceindustry.core.thermal.ThermalNetworkSolver;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.InMemoryVoxelWorld;
import com.spaceindustry.core.world.VoxelPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T09DuctNetworkTest {

    private static InMemoryVoxelWorld ductCorridor(int length, MaterialTier shellTier) {
        InMemoryVoxelWorld world = new InMemoryVoxelWorld();
        // West grille at (0, 2, 0), duct cells (1..length, 2, 0), east grille at (length+1, 2, 0)
        world.setGrille(new VoxelPos(0, 2, 0), Direction6.EAST, 0.6);
        world.setGrille(new VoxelPos(length + 1, 2, 0), Direction6.WEST, 0.6);
        for (int x = 1; x <= length; x++) {
            VoxelPos d = new VoxelPos(x, 2, 0);
            world.setDuct(d);
            if (shellTier != null) {
                for (Direction6 perp : new Direction6[]{Direction6.UP, Direction6.DOWN, Direction6.NORTH, Direction6.SOUTH}) {
                    world.setSolid(d.offset(perp), shellTier, false);
                }
            }
        }
        return world;
    }

    @Test
    void symmetryZeroValveAndIsothermalDuctBehavior() {
        SimParams params = SimParams.defaults();
        ThermalNetworkSolver solver = new ThermalNetworkSolver(params);

        // Swap room A and room B order -> symmetric heat transfer
        ThermalEdge ab = new ThermalEdge.DuctLink(0, 1, 10, 0.6, 0.6, 0.50, true);
        ThermalEdge ba = new ThermalEdge.DuctLink(1, 0, 10, 0.6, 0.6, 0.50, true);
        ThermalNetworkSolver.StepResult r1 = solver.step(0.25, new double[]{120, 120}, new double[]{6000, 2400},
                new double[]{4.64, 8.64}, new double[]{0, 0}, List.of(ab));
        ThermalNetworkSolver.StepResult r2 = solver.step(0.25, new double[]{120, 120}, new double[]{2400, 6000},
                new double[]{8.64, 4.64}, new double[]{0, 0}, List.of(ba));
        assertEquals(r1.storedHeatAfter()[0], r2.storedHeatAfter()[1], 1e-9);
        assertEquals(r1.storedHeatAfter()[1], r2.storedHeatAfter()[0], 1e-9);

        // Closed valve on one end -> zero flow and zero duct loss
        ThermalEdge closed = new ThermalEdge.DuctLink(0, 1, 10, 0.6, 0.0, 1.60, true);
        ThermalNetworkSolver.StepResult rc = solver.step(0.25, new double[]{120, 120}, new double[]{6000, 2400},
                new double[]{4.64, 8.64}, new double[]{0, 0}, List.of(closed));
        assertEquals(0.0, rc.edgeHeatAtoB()[0], 1e-12);
        assertEquals(0.0, rc.ductHeatLoss()[0], 1e-12);
        assertEquals(0.0, rc.ductHeatLoss()[1], 1e-12);

        // Isothermal rooms above ambient -> zero net directional flow, symmetric duct loss
        ThermalNetworkSolver.StepResult ri = solver.step(0.25, new double[]{120, 120}, new double[]{4800, 4800},
                new double[]{5.0, 5.0}, new double[]{0, 0}, List.of(ab));
        assertEquals(0.0, ri.edgeHeatAtoB()[0], 1e-12);
        assertEquals(ri.ductHeatLoss()[0], ri.ductHeatLoss()[1], 1e-12);
        assertTrue(ri.ductHeatLoss()[0] > 0.0);
    }

    @Test
    void ductScannerChecksInsulationLengthLimitBranchingAndMissingEndCap() {
        SimParams params = SimParams.defaults();
        DuctScanner scanner = new DuctScanner(params);

        InMemoryVoxelWorld insulated = ductCorridor(10, MaterialTier.T1);
        DuctScanResult rIns = scanner.scanFromGrille(insulated, new VoxelPos(0, 2, 0),
                p -> p.equals(new VoxelPos(-1, 2, 0)) ? "A" : p.equals(new VoxelPos(12, 2, 0)) ? "B" : null);
        assertTrue(rIns.valid());
        assertEquals(10, rIns.length());
        assertEquals(0.50, rIns.totalShellConductanceK(), 1e-9);

        InMemoryVoxelWorld bare = ductCorridor(10, null);
        DuctScanResult rBare = scanner.scanFromGrille(bare, new VoxelPos(0, 2, 0),
                p -> p.equals(new VoxelPos(-1, 2, 0)) ? "A" : p.equals(new VoxelPos(12, 2, 0)) ? "B" : null);
        assertTrue(rBare.valid());
        assertEquals(1.60, rBare.totalShellConductanceK(), 1e-9);

        // Mixed insulation: 5 insulated + 5 bare
        InMemoryVoxelWorld mixed = ductCorridor(10, MaterialTier.T1);
        mixed.setSolid(new VoxelPos(6, 3, 0), MaterialTier.T2, false);
        for (int x = 7; x <= 10; x++) {
            mixed.setAir(new VoxelPos(x, 3, 0));
        }
        DuctScanResult rMix = scanner.scanFromGrille(mixed, new VoxelPos(0, 2, 0),
                p -> p.equals(new VoxelPos(-1, 2, 0)) ? "A" : p.equals(new VoxelPos(12, 2, 0)) ? "B" : null);
        assertEquals(5 * 0.05 + 5 * 0.16, rMix.totalShellConductanceK(), 1e-9);

        // Length 24 valid vs 25 invalid
        InMemoryVoxelWorld len24 = ductCorridor(24, MaterialTier.T1);
        assertTrue(scanner.scanFromGrille(len24, new VoxelPos(0, 2, 0),
                p -> p.x() < 0 ? "A" : p.x() > 25 ? "B" : null).valid());
        InMemoryVoxelWorld len25 = ductCorridor(25, MaterialTier.T1);
        DuctScanResult r25 = scanner.scanFromGrille(len25, new VoxelPos(0, 2, 0),
                p -> p.x() < 0 ? "A" : p.x() > 26 ? "B" : null);
        assertFalse(r25.valid());

        // Branching
        InMemoryVoxelWorld branched = ductCorridor(4, MaterialTier.T1);
        branched.setDuct(new VoxelPos(2, 3, 0));
        DuctScanResult rBr = scanner.scanFromGrille(branched, new VoxelPos(0, 2, 0),
                p -> p.x() < 0 ? "A" : p.x() > 5 ? "B" : null);
        assertFalse(rBr.valid());
        assertEquals(new VoxelPos(2, 2, 0), rBr.faultPos());

        // Missing end cap
        InMemoryVoxelWorld noCap = ductCorridor(4, MaterialTier.T1);
        noCap.setAir(new VoxelPos(5, 2, 0));
        DuctScanResult rNoCap = scanner.scanFromGrille(noCap, new VoxelPos(0, 2, 0),
                p -> p.x() < 0 ? "A" : null);
        assertFalse(rNoCap.valid());

        // Same-room loopback
        InMemoryVoxelWorld loop = ductCorridor(4, MaterialTier.T1);
        DuctScanResult rLoop = scanner.scanFromGrille(loop, new VoxelPos(0, 2, 0), p -> "A");
        assertFalse(rLoop.valid());
    }
}
