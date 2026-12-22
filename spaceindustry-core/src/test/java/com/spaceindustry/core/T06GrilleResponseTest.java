package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.DebouncedAlert;
import com.spaceindustry.core.sim.FactorySimulation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T06GrilleResponseTest {

    // Appendix A.1 reference values (staggered beds, 600-900 s average)
    private static final double[] REF_TS = {126.0, 104.2, 82.2, 75.9, 71.8, 69.6, 68.8, 68.1, 67.6, 67.3, 66.8};
    private static final double[] REF_TG = {20.0, 31.7, 35.2, 37.6, 39.8, 41.7, 43.6, 45.2, 46.7, 48.0, 49.0};

    @Test
    void elevenOpeningStepsMatchAppendixA1Within02C() {
        SimParams params = SimParams.defaults();
        for (int step = 0; step <= 10; step++) {
            double u = step / 10.0;
            FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, u, true);
            sim.setUnlimitedCoal(true);
            sim.setUnlimitedOre(true);
            sim.setUnlimitedOutput(true);
            sim.runSeconds(900.0);

            FactorySimulation.WindowStats stats = sim.windowStats(600.0, 900.0);
            assertEquals(REF_TS[step], stats.avgSmeltTempC(), 0.2, "TS mismatch at u=" + u);
            assertEquals(REF_TG[step], stats.avgGreenTempC(), 0.2, "TG mismatch at u=" + u);

            if (step <= 1) {
                assertTrue(stats.avgSmeltTempC() >= 96.0);
                assertTrue(stats.avgGreenTempC() < 35.0);
            } else if (step >= 3 && step <= 5) {
                assertTrue(stats.avgSmeltRate() >= 0.94);
                assertTrue(stats.avgCropRate() >= 0.95);
            } else if (step >= 6) {
                assertTrue(stats.avgGreenTempC() > 43.0);
            }
            if (step >= 9) {
                assertEquals(0.0, stats.avgCropRate(), 1e-6);
            }
        }
    }

    @Test
    void debouncedAlertRequiresThreeFullSecondsToActivateAndClear() {
        DebouncedAlert alert = new DebouncedAlert(43.0, 42.0, true, 3.0);
        // Brief spike for 2.75 s must not trigger
        for (int i = 0; i < 11; i++) {
            alert.update(43.5, 0.25);
        }
        assertFalse(alert.isActive());

        // Reset below on-threshold for one step, then 2.75 s again
        alert.update(42.5, 0.25);
        for (int i = 0; i < 11; i++) {
            alert.update(43.5, 0.25);
        }
        assertFalse(alert.isActive());

        // Hold one more step (3.0 s total) -> activates
        alert.update(43.5, 0.25);
        assertTrue(alert.isActive());

        // Dip to 41.5 for 2.75 s -> stays active
        for (int i = 0; i < 11; i++) {
            alert.update(41.5, 0.25);
        }
        assertTrue(alert.isActive());

        // Complete 3.0 s below off-threshold -> clears
        alert.update(41.5, 0.25);
        assertFalse(alert.isActive());
    }

    @Test
    void dryerHasTwoStageAlerts65NearScorchAnd68ScorchStop() {
        SimParams params = SimParams.defaults();
        FactorySimulation sim = FactorySimulation.createSection7DoubleRoom(params, 0.4, true);
        assertEquals(65.0, params.dryerNearScorchOnC());
        assertEquals(68.0, params.dryerScorchOnC());
        assertEquals(62.0, params.dryerScorchOffC());
        assertEquals(0.0, params.dryerCurve().sample(68.0), 1e-9);
        assertTrue(params.dryerCurve().sample(65.0) < 1.0);
        assertFalse(sim.dryerNearScorchAlertActive());
        assertFalse(sim.dryerScorchStopAlertActive());
    }
}
