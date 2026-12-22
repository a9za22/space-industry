package com.spaceindustry.core;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.sim.HeatLedger;
import com.spaceindustry.core.sim.BurnerState;
import com.spaceindustry.core.sim.FuelType;
import com.spaceindustry.core.steam.FireboxGrateState;
import com.spaceindustry.core.steam.SaturationCurve;
import com.spaceindustry.core.steam.SteamFluidPortController;
import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamMassLedger;
import com.spaceindustry.core.steam.SteamParams;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SteamStateAndEosTest {
    @Test void eosIsMonotoneAndRecoversGaugePressureFromMassEnthalpyVolume() {
        SteamParams p = SteamParams.defaults();
        double p1 = SteamLoopState.computeGaugePressureKpa(p, 1.0, p.latentHeatHfg(), 4.0);
        double p2 = SteamLoopState.computeGaugePressureKpa(p, 2.0, 2.0 * p.latentHeatHfg(), 4.0);
        double p3 = SteamLoopState.computeGaugePressureKpa(p, 2.0, 2.0 * p.latentHeatHfg(), 2.0);
        assertTrue(p1 > 0.0 && p2 > p1 && p3 > p2 && p3 <= p.pMaxKpa());
    }

    @Test void emptyChamberAndZeroRpmStayFinite() {
        SteamParams p = SteamParams.defaults();
        SteamLoopState s = SteamLoopState.empty("loop-0", 1L, 0.0, 0.0);
        assertEquals(0.0, s.specificEnthalpyHigh());
        assertEquals(0.0, s.specificEnthalpyLow());
        assertEquals(0.0, s.gaugePressureHighKpa(p));
        assertEquals(0.0, s.gaugePressureLowKpa(p));
        assertEquals(100.0, s.tSatHighC(p), 1e-9);
        assertEquals(0.0, SteamLoopState.computeBaseCapacity(120.0, 0.0));
        assertTrue(Double.isFinite(s.gaugePressureHighKpa(p)));
    }

    @Test void saturationCurveIsMonotoneAndBounded() {
        SaturationCurve c = SteamParams.defaults().saturationCurve();
        assertEquals(100.0, c.tSatFromGaugeKpa(0.0), 1e-9);
        assertEquals(120.0, c.tSatFromGaugeKpa(100.0), 1e-9);
        assertEquals(144.0, c.tSatFromGaugeKpa(300.0), 1e-9);
        assertEquals(165.0, c.tSatFromGaugeKpa(600.0), 1e-9);
        assertEquals(100.0, c.tSatFromGaugeKpa(-50.0), 1e-9);
        assertEquals(165.0, c.tSatFromGaugeKpa(9999.0), 1e-9);
        assertEquals(300.0, c.gaugeKpaFromTSat(144.0), 1e-6);
    }

    @Test void massAndHeatLedgersCancelInternalTransfers() {
        SteamMassLedger ml = new SteamMassLedger(10.0);
        ml.recordSubstep(0.25, 8.0, 1.0, 0.6, 0.3, 0.5, 0.4, 0.1, 0.1);
        assertTrue(ml.maxSubstepResidual() < 1e-9);
        HeatLedger hl = new HeatLedger(1000.0);
        hl.recordSteamSubstep(0.25, 1100.0, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0);
        assertTrue(hl.maxSubstepResidualPerSec() < 1e-9);
    }

    @Test void snapshotAndRestoreCopyAllMutableFields() {
        SteamLoopState original = new SteamLoopState(
                "loop-7", 3L, 42L,
                5.0, 2.0, 1.0, 0.5, 500.0, 250.0, 4.0, 2.0, 0.25);
        SteamLoopState snap = original.snapshot();

        original.setGeneration(4L);
        original.setLastCommitNonce(43L);
        original.setWaterMassKg(0.1);
        original.setCondensateMassKg(0.2);
        original.setHighSteamMassKg(0.3);
        original.setLowSteamMassKg(0.4);
        original.setHighSteamInternalU(0.5);
        original.setLowSteamInternalU(0.6);
        original.setHighChamberVolume(0.7);
        original.setLowChamberVolume(0.8);
        original.setPendingReturnKg(0.9);

        assertEquals("loop-7", snap.loopId());
        assertEquals(3L, snap.generation());
        assertEquals(42L, snap.lastCommitNonce());
        assertEquals(5.0, snap.waterMassKg());
        assertEquals(2.0, snap.condensateMassKg());
        assertEquals(1.0, snap.highSteamMassKg());
        assertEquals(0.5, snap.lowSteamMassKg());
        assertEquals(500.0, snap.highSteamInternalU());
        assertEquals(250.0, snap.lowSteamInternalU());
        assertEquals(4.0, snap.highChamberVolume());
        assertEquals(2.0, snap.lowChamberVolume());
        assertEquals(0.25, snap.pendingReturnKg());

        original.restoreFrom(snap);
        assertEquals(3L, original.generation());
        assertEquals(42L, original.lastCommitNonce());
        assertEquals(5.0, original.waterMassKg());
        assertEquals(2.0, original.condensateMassKg());
        assertEquals(1.0, original.highSteamMassKg());
        assertEquals(0.5, original.lowSteamMassKg());
        assertEquals(500.0, original.highSteamInternalU());
        assertEquals(250.0, original.lowSteamInternalU());
        assertEquals(4.0, original.highChamberVolume());
        assertEquals(2.0, original.lowChamberVolume());
        assertEquals(0.25, original.pendingReturnKg());

        // Mutating the restored state afterwards must not mutate the snapshot.
        original.setWaterMassKg(99.0);
        assertEquals(5.0, snap.waterMassKg());
    }

    @Test void restoreFromRejectsMismatchedLoopId() {
        SteamLoopState target = new SteamLoopState(
                "loop-a", 1L, 2L,
                1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0);
        SteamLoopState other = new SteamLoopState(
                "loop-b", 10L, 20L,
                11.0, 12.0, 13.0, 14.0, 15.0, 16.0, 17.0, 18.0, 19.0);

        assertThrows(IllegalArgumentException.class, () -> target.restoreFrom(other),
                "restoring another loop's snapshot must be rejected");
        assertThrows(IllegalArgumentException.class, () -> target.restoreFrom(other.snapshot()),
                "restoring another loop's snapshot copy must be rejected");
        assertEquals("loop-a", target.loopId());
        assertEquals(1L, target.generation());
        assertEquals(2L, target.lastCommitNonce());
        assertEquals(1.0, target.waterMassKg());
        assertEquals(2.0, target.condensateMassKg());
        assertEquals(3.0, target.highSteamMassKg());
        assertEquals(4.0, target.lowSteamMassKg());
        assertEquals(5.0, target.highSteamInternalU());
        assertEquals(6.0, target.lowSteamInternalU());
        assertEquals(7.0, target.highChamberVolume());
        assertEquals(8.0, target.lowChamberVolume());
        assertEquals(9.0, target.pendingReturnKg());

        SteamLoopState sameLoop = new SteamLoopState(
                "loop-a", 3L, 4L,
                0.5, 0.25, 0.1, 0.2, 30.0, 40.0, 1.5, 2.5, 0.75);
        target.restoreFrom(sameLoop);
        assertEquals(3L, target.generation());
        assertEquals(4L, target.lastCommitNonce());
        assertEquals(0.5, target.waterMassKg());
        assertEquals(0.75, target.pendingReturnKg());
    }

    @Test void defaultsRespectGlobalConstraints() {
        SteamParams p = SteamParams.defaults();
        assertEquals(101.325, p.pAtmKpa(), 1e-12);
        assertTrue(p.etaCap() + p.etaLoss() <= 0.95 + 1e-12);
        assertEquals(8, p.maxIter());
        assertEquals(4, p.maxSubsplits());
        assertNotNull(p.saturationCurve());
        SimParams sp = SimParams.defaults();
        assertEquals(4, sp.substepsPerSecond());
        assertNotNull(sp.steamParams());
        assertEquals(101.325, sp.steamParams().pAtmKpa(), 1e-12);
    }

    @Test void defaultsPreserveValueEquality() {
        assertEquals(new SaturationCurve(600.0), new SaturationCurve(600.0));
        assertEquals(new SaturationCurve(600.0).hashCode(), new SaturationCurve(600.0).hashCode());
        assertEquals(SteamParams.defaults(), SteamParams.defaults());
        assertEquals(SimParams.defaults(), SimParams.defaults());
        assertEquals(SimParams.defaults().hashCode(), SimParams.defaults().hashCode());
    }

    private static SteamParams paramsWith(double pAtmKpa, double etaCap, double etaLoss) {
        SteamParams d = SteamParams.defaults();
        return new SteamParams(pAtmKpa, d.pMaxKpa(), d.latentHeatHfg(), d.kEvap(), d.kCond(),
                d.kEos(), d.vCell(), d.vMin(), d.condCapKgPerPipe(), d.dPiston(),
                d.etaMech(), etaCap, etaLoss, d.kSuPerU(), d.kRpm(),
                d.pRatedKpa(), d.rpmMax(), d.pReliefDefaultKpa(),
                d.solidThermalMassPerBrick(), d.openExhaustCoeff(), d.reliefCoeff(),
                d.maxIter(), d.maxSubsplits(), d.saturationCurve());
    }

    @Test void steamParamsRejectNonFiniteAtmosphereAndEfficiencies() {
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(Double.NaN, 0.85, 0.08),
                "NaN pAtmKpa must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(Double.POSITIVE_INFINITY, 0.85, 0.08),
                "infinite pAtmKpa must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(101.325, Double.NaN, 0.08),
                "NaN etaCap must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(101.325, 0.85, Double.NaN),
                "NaN etaLoss must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(101.325, Double.POSITIVE_INFINITY, 0.08),
                "infinite etaCap must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(101.325, 0.96, 0.0),
                "etaCap above 0.95 must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> paramsWith(101.325, 0.85, 0.11),
                "etaCap + etaLoss above 0.95 must be rejected");
        // Documented 1e-9 tolerance accepts decimal sums such as 0.85 + 0.10 = 0.9500000000000001.
        SteamParams boundary = paramsWith(101.325, 0.85, 0.10);
        assertEquals(0.95, boundary.etaCap() + boundary.etaLoss(), 1e-9);
    }

    @Test void ledgersRejectNonFiniteValuesAndNonPositiveDt() {
        HeatLedger hl = new HeatLedger(1000.0);
        assertThrows(IllegalArgumentException.class,
                () -> hl.recordSteamSubstep(0.0, 1100.0, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0),
                "dt == 0 must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> hl.recordSteamSubstep(-0.25, 1100.0, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0),
                "negative dt must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> hl.recordSteamSubstep(Double.NaN, 1100.0, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0),
                "NaN dt must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> hl.recordSteamSubstep(0.25, Double.NaN, 200.0, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0),
                "NaN stored heat must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> hl.recordSteamSubstep(0.25, 1100.0, Double.POSITIVE_INFINITY, 20.0, 5.0, 10.0, 30.0, 15.0, 12.0, 8.0, 0.0),
                "infinite burner heat must be rejected");

        SteamMassLedger ml = new SteamMassLedger(10.0);
        assertThrows(IllegalArgumentException.class,
                () -> ml.recordSubstep(0.0, 8.0, 1.0, 0.6, 0.3, 0.5, 0.4, 0.1, 0.1),
                "dt == 0 must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> ml.recordSubstep(Double.NaN, 8.0, 1.0, 0.6, 0.3, 0.5, 0.4, 0.1, 0.1),
                "NaN dt must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> ml.recordSubstep(0.25, 8.0, Double.NaN, 0.6, 0.3, 0.5, 0.4, 0.1, 0.1),
                "NaN condensate mass must be rejected");
        assertThrows(IllegalArgumentException.class,
                () -> ml.recordSubstep(0.25, 8.0, 1.0, 0.6, 0.3, 0.5, 0.4, Double.POSITIVE_INFINITY, 0.1),
                "infinite relief mass must be rejected");
    }

    @Test void fireboxOnRemovedResetsWrappedBurnerReference() {
        FireboxGrateState grate = new FireboxGrateState(SimParams.defaults());
        assertEquals(2, grate.loadCoal(2));
        assertEquals(1, grate.loadBriquette(1));
        BurnerState retained = grate.burner();
        grate.tick(0.25, 120.0, false, false, 0.0);
        grate.tick(0.25, 160.0, false, false, 0.25);
        assertTrue(retained.isSmothered(), "burner must be smothered at 160 C");
        assertEquals(FuelType.BRIQUETTE, retained.activeFuel(), "briquette has priority and must be lit");
        assertTrue(retained.briquetteBurnedSeconds() > 0.0);

        FireboxGrateState.RemovedFuel removed = grate.onRemoved();
        assertEquals(2, removed.coal(), "unignited coal slot is returned");
        assertEquals(0, removed.briquette(), "the lit briquette is never refunded");
        assertTrue(grate.isRemoved());
        assertEquals(FuelType.NONE, retained.activeFuel(), "retained burner must be cleared");
        assertEquals(0.0, retained.remainingFuelSeconds(), 0.0, "retained burner fuel seconds must clear");
        assertTrue(!retained.isSmothered(), "retained burner smothered flag must clear");
        assertEquals(0, retained.coalBuffer());
        assertEquals(0, retained.briquetteBuffer());
        assertEquals(0.0, retained.briquetteBurnedSeconds(), 0.0, "retained burner stats must reset");
        assertEquals(0, grate.onRemoved().total(), "onRemoved must be one-shot");
    }

    @Test void steamFluidPortCappedFillRespectsCasingHeadroom() {
        SteamFluidPortController controller = new SteamFluidPortController();
        SteamLoopState loop = SteamLoopState.empty("cap-loop", 5L, 4.0, 2.0);
        assertEquals(4000, SteamFluidPortController.WATER_CAP_PER_CASING_MB);
        assertEquals(8000, SteamFluidPortController.waterTankCapacityMb(2));
        assertEquals(8000, SteamFluidPortController.waterHeadroomMb(loop, 2));

        int simulated = controller.fill(loop, 5L, false, 5000, 8000, false);
        assertEquals(5000, simulated, "SIMULATE returns capped preview without mutating");
        assertEquals(0.0, loop.waterMassKg(), 0.0);

        int first = controller.fill(loop, 5L, false, 3000, 8000, true);
        assertEquals(3000, first);
        assertEquals(3.0, loop.waterMassKg(), 0.0);
        assertEquals(5000, SteamFluidPortController.waterHeadroomMb(loop, 2));

        // Request exceeds remaining headroom: only 5000 mB ... but 2 casings cap 8000.
        int second = controller.fill(loop, 5L, false, 6000, 5000, true);
        assertEquals(5000, second, "capped fill must clamp to remaining headroom");
        assertEquals(8.0, loop.waterMassKg(), 0.0);
        assertEquals(0, SteamFluidPortController.waterHeadroomMb(loop, 2));
        int full = controller.fill(loop, 5L, false, 1000, 0, true);
        assertEquals(0, full, "zero headroom must reject further fill");
        assertEquals(8.0, loop.waterMassKg(), 0.0);
        // Stale generation rejection still applies to the capped overload.
        assertEquals(0, controller.fill(loop, 4L, false, 100, 4000, true));
        assertEquals(0, controller.fill(loop, 5L, true, 100, 4000, true));
    }
}
