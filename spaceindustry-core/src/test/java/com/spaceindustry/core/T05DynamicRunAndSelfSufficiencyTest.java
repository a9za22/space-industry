package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.FactorySimulation;
import com.spaceindustry.core.sim.ProductionMetrics;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class T05DynamicRunAndSelfSufficiencyTest {

    private static SelfSuffOutcome runSelfSuff(SimParams params, int beds, int dryers, double opening) {
        FactorySimulation sim = FactorySimulation.createCustomDoubleRoom(params, opening, 2, beds, dryers, false);
        sim.setCoal(3);
        sim.setUnlimitedOre(true);
        sim.setUnlimitedOutput(true);

        boolean snapped = false;
        double snapTime = 0.0;
        double resStart = 0.0;
        int batchesStart = 0;
        double flameoutStart = 0.0;
        int coalRemoved = 0;

        while (sim.timeSeconds() < 3600.0) {
            sim.step();
            if (!snapped && sim.hasEvent("first_brick_burn") && sim.burner().activeFuel() == com.spaceindustry.core.sim.FuelType.BRIQUETTE) {
                coalRemoved = sim.removeAllRemainingCoal();
                snapTime = sim.timeSeconds();
                resStart = sim.reserveBurnableSeconds();
                batchesStart = sim.smelterBatchesCompleted();
                flameoutStart = sim.burner().flameoutSeconds();
                snapped = true;
            }
            if (snapped && sim.timeSeconds() >= snapTime + 600.0 - 1e-9) {
                break;
            }
        }
        assertTrue(snapped, "Snapshot should occur on first briquette ignition");
        int batches = sim.smelterBatchesCompleted() - batchesStart;
        double flameout = sim.burner().flameoutSeconds() - flameoutStart;
        double resEnd = sim.reserveBurnableSeconds();
        return new SelfSuffOutcome(coalRemoved, snapTime, batches, flameout, resStart, resEnd,
                batches >= 48 && flameout == 0.0 && resEnd + 1e-8 >= resStart);
    }

    private record SelfSuffOutcome(int coalRemoved, double snapTime, int batches, double flameout,
                                   double resStart, double resEnd, boolean pass) {}

    @Test
    void selfSufficiency15BreaksEven16HasMargin18RecommendedPreset() {
        SimParams params = SimParams.defaults();

        SelfSuffOutcome b15 = runSelfSuff(params, 15, 2, 0.4);
        assertTrue(b15.pass());
        assertEquals(1, b15.coalRemoved());
        assertEquals(60, b15.batches());
        assertEquals(b15.resStart(), b15.resEnd(), 0.25);

        SelfSuffOutcome b16 = runSelfSuff(params, 16, 2, 0.4);
        assertTrue(b16.pass());
        assertEquals(40.0, b16.resEnd() - b16.resStart(), 1.0);

        SelfSuffOutcome b18 = runSelfSuff(params, 18, 2, 0.4);
        assertTrue(b18.pass());
        assertEquals(60, b18.batches());
        assertEquals(120.0, b18.resEnd() - b18.resStart(), 1.0);

        SelfSuffOutcome b18_50 = runSelfSuff(params, 18, 2, 0.5);
        assertTrue(b18_50.pass());
        assertEquals(54, b18_50.batches());
        assertEquals(120.0, b18_50.resEnd() - b18_50.resStart(), 1.0);
    }

    @Test
    void twentyFourSecondBriquetteSensitivityMatchesAppendixA4() {
        SimParams p24 = SimParams.defaults().withBriquetteBurnSeconds(24.0);
        SelfSuffOutcome b10 = runSelfSuff(p24, 10, 2, 0.4);
        assertTrue(b10.pass());
        assertEquals(b10.resStart(), b10.resEnd(), 0.5);

        SelfSuffOutcome b12 = runSelfSuff(p24, 12, 2, 0.4);
        assertTrue(b12.pass());
        assertEquals(120.0, b12.resEnd() - b12.resStart(), 1.0);
    }

    @Test
    void thirtyMinuteCoalVsRecirculationCalculatesCoalSavingsAndMetrics() {
        SimParams params = SimParams.defaults();
        FactorySimulation pureCoal = FactorySimulation.createSection7DoubleRoom(params, 0.4, true);
        pureCoal.setUnlimitedCoal(true);
        pureCoal.setUnlimitedOre(true);
        pureCoal.setUnlimitedOutput(true);
        pureCoal.setRecirculateBriquettes(false);
        pureCoal.runSeconds(1800.0);

        FactorySimulation recirc = FactorySimulation.createSection7DoubleRoom(params, 0.4, true);
        recirc.setUnlimitedCoal(true);
        recirc.setUnlimitedOre(true);
        recirc.setUnlimitedOutput(true);
        recirc.setRecirculateBriquettes(true);
        recirc.runSeconds(1800.0);

        ProductionMetrics mPure = pureCoal.metrics();
        ProductionMetrics mRec = recirc.metrics();
        assertTrue(mPure.totalCoalEquivUsed() > mRec.totalCoalEquivUsed());
        assertEquals(0.0, mPure.biofuelRatio().orElseThrow(), 1e-9);
        assertTrue(mRec.biofuelRatio().orElseThrow() > 0.30);
        assertTrue(recirc.ingotsProduced() >= 150);

        double coalSavings = 1.0 - mRec.totalCoalEquivUsed() / mPure.totalCoalEquivUsed();
        assertTrue(coalSavings > 0.30, "Expected coal savings > 30%, got " + coalSavings);
        assertFalse(mRec.zeroExternalCoal());
    }
}
