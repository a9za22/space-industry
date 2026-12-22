package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.FactorySimulation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T13FaultPresetTest {

    private record FaultResult(double normAvg, double normMax, double peak90, Double firstOver43,
                               double longestOver43, boolean robust) {}

    private static FaultResult runFault(double opening, boolean stagger) {
        SimParams params = SimParams.defaults();
        FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, opening, stagger);
        sim.setUnlimitedCoal(true);
        sim.setUnlimitedOre(true);
        sim.setUnlimitedOutput(true);
        sim.runSeconds(900.0);

        FactorySimulation.WindowStats norm = sim.windowStats(600.0, 900.0);
        sim.setUnlimitedOre(false);

        double t0 = -1.0;
        while (sim.timeSeconds() < 1100.0) {
            sim.step();
            if (sim.allSmeltersIdle()) {
                t0 = sim.timeSeconds();
                break;
            }
        }
        assertTrue(t0 > 0.0);
        sim.runUntil(t0 + 90.0);

        double run = 0.0;
        double best = 0.0;
        double peak = -1e9;
        Double first = null;
        for (FactorySimulation.Sample sample : sim.samplesInWindow(t0, t0 + 90.0)) {
            peak = Math.max(peak, sample.greenTempC());
            if (sample.greenTempC() > 43.0) {
                run += 0.25;
                best = Math.max(best, run);
                if (first == null) {
                    first = sample.timeSeconds() - t0;
                }
            } else {
                run = 0.0;
            }
        }
        boolean robust = norm.avgGreenTempC() >= 38.0
                && norm.maxGreenTempC() <= 42.2
                && best >= 10.0
                && peak >= 44.0;
        return new FaultResult(norm.avgGreenTempC(), norm.maxGreenTempC(), peak, first, best, robust);
    }

    @Test
    void opening40PassesBothStaggerAndSync50SyncExceedsMargin30Fails() {
        FaultResult r30Stagger = runFault(0.3, true);
        FaultResult r30Sync = runFault(0.3, false);
        assertFalse(r30Stagger.robust());
        assertFalse(r30Sync.robust());

        FaultResult r40Stagger = runFault(0.4, true);
        FaultResult r40Sync = runFault(0.4, false);
        assertTrue(r40Stagger.robust(), "40% stagger failed: " + r40Stagger);
        assertTrue(r40Sync.robust(), "40% sync failed: " + r40Sync);
        assertEquals(46.18, r40Stagger.peak90(), 0.2);
        assertEquals(46.28, r40Sync.peak90(), 0.2);
        assertTrue(r40Stagger.longestOver43() >= 60.0);
        assertTrue(r40Sync.longestOver43() >= 60.0);

        FaultResult r50Stagger = runFault(0.5, true);
        FaultResult r50Sync = runFault(0.5, false);
        assertTrue(r50Stagger.robust());
        assertFalse(r50Sync.robust(), "50% sync should exceed 42.2C ceiling: " + r50Sync);
    }
}
