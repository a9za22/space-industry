package com.spaceindustry.core;

import com.spaceindustry.core.visual.SteamPistonKinematics;
import com.spaceindustry.core.visual.SteamPistonKinematics.Animator;
import com.spaceindustry.core.visual.SteamPistonKinematics.Pose;
import com.spaceindustry.core.visual.SteamPistonKinematics.VisualRegime;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SteamPistonKinematicsTest {
    @Test
    void exactRpmToRadiansPerTickCompletesOneRevPerSecondAt60Rpm() {
        Animator anim = new Animator(0.0);
        anim.snapRpmForTest(60.0);
        anim.update(0.0, 60.0, false, false, false);

        double totalAdvance = 0.0;
        double prev = anim.phaseRad();
        int tdcCount = 0;
        int bdcCount = 0;
        for (int t = 1; t <= 20; t++) {
            Pose p = anim.update(t, 60.0, false, false, false);
            double step = p.largeGearAngleRad() - prev;
            if (step < -Math.PI) {
                step += 2.0 * Math.PI;
            }
            assertTrue(step > 0.0 && step < 0.4, "Expected ~0.314 rad/tick at 60 RPM, got " + step);
            totalAdvance += step;
            prev = p.largeGearAngleRad();
            if (p.tdcExhaustA()) tdcCount++;
            if (p.bdcExhaustB()) bdcCount++;
        }
        assertEquals(2.0 * Math.PI, totalAdvance, 1e-6,
                "60 RPM must complete exactly 1 revolution (2pi rad) in 20 ticks (1 second)");
        assertEquals(1, tdcCount, "One revolution must trigger side A (TDC) exhaust once");
        assertEquals(1, bdcCount, "One revolution must trigger side B (BDC) exhaust once");
    }

    @Test
    void rpmChangesNeverCausePhaseJumpsOrBackwardReversals() {
        Animator anim = new Animator(0.5);
        anim.snapRpmForTest(30.0);
        anim.update(0.0, 30.0, false, false, false);

        double[] targetSchedule = {30.0, 30.0, 96.0, 96.0, 12.0, 12.0, 0.0, 0.0, 64.0};
        double prev = anim.phaseRad();
        for (int i = 0; i < targetSchedule.length; i++) {
            Pose p = anim.update(i + 1, targetSchedule[i], false, false, false);
            double diff = p.largeGearAngleRad() - prev;
            if (diff < -Math.PI) {
                diff += 2.0 * Math.PI;
            }
            double maxPossibleStep = 100.0 * SteamPistonKinematics.OMEGA_PER_RPM_TICK + 1e-6;
            assertTrue(diff >= -1e-9 && diff <= maxPossibleStep,
                    "Phase must advance continuously without jumps on RPM change, got diff=" + diff);
            prev = p.largeGearAngleRad();
        }
    }

    @Test
    void meshingGearRatioAndSliderCrankClosureHoldAcrossFullCircle() {
        for (int deg = 0; deg < 360; deg++) {
            double theta = Math.toRadians(deg);
            Pose p = SteamPistonKinematics.poseAt(theta, 48.0, deg, VisualRegime.LOADED, false, false, false);

            // Exact 2:1 counter-rotation with half-tooth pinion valley offset at theta=0.
            assertEquals(-2.0 * p.largeGearAngleRad() + Math.PI / 8.0, p.smallGearAngleRad(), 1e-9);
            assertEquals(p.largeGearAngleRad(), p.flywheelAngleRad(), 1e-9);

            // Exact slider-crank closure: connecting rod starting at (crossheadX, 8.0)
            // tilted by conrodTiltRad must land exactly on (crankPinX, crankPinZ).
            double L = SteamPistonKinematics.CONROD_LENGTH_PX;
            double endX = p.crossheadXPx() + L * Math.cos(p.conrodTiltRad());
            double endZ = SteamPistonKinematics.CRANK_CENTER_Z_PX - L * Math.sin(p.conrodTiltRad());
            assertEquals(p.crankPinXPx(), endX, 1e-9, "Connecting rod big-end X mismatch at deg=" + deg);
            assertEquals(p.crankPinZPx(), endZ, 1e-9, "Connecting rod big-end Z mismatch at deg=" + deg);

            // Crosshead stays strictly outside cylinder gland (3.2 px) and clear of gear hub.
            assertTrue(p.crossheadXPx() >= 3.4 - 1e-9 && p.crossheadXPx() <= 6.2 + 1e-9,
                    "Crosshead X out of cylinder-clear bounds [3.4, 6.2]: " + p.crossheadXPx());
            assertTrue(Math.abs(Math.toDegrees(p.conrodTiltRad())) <= 26.5,
                    "Connecting rod tilt bounded within +/-26.5 deg");
        }
    }

    @Test
    void startupLoadedSurgingReliefAndStopCoastTransitionsAreDistinct() {
        Animator anim = new Animator(0.0);
        Pose p0 = anim.update(0.0, 0.0, false, false, false);
        assertEquals(VisualRegime.STOPPED, p0.regime());

        // Startup ramp from 0 -> 60 RPM
        Pose pStart = anim.update(1.0, 60.0, false, false, false);
        assertEquals(VisualRegime.STARTUP, pStart.regime());
        assertTrue(pStart.visualRpm() > 0.0 && pStart.visualRpm() < 60.0);

        // Reach steady loaded state
        Pose pLoaded = pStart;
        for (int t = 2; t <= 40; t++) {
            pLoaded = anim.update(t, 60.0, false, false, false);
        }
        assertEquals(VisualRegime.LOADED, pLoaded.regime());
        assertEquals(0.0, pLoaded.surgingWobbleRad(), 1e-9);

        // Surging state adds angular wobble
        Pose pSurge = anim.update(41.0, 60.0, true, false, false);
        assertEquals(VisualRegime.SURGING, pSurge.regime());
        assertNotEquals(0.0, pSurge.surgingWobbleRad());

        // Relief active state
        Pose pRelief = anim.update(42.0, 60.0, false, true, false);
        assertEquals(VisualRegime.RELIEF, pRelief.regime());

        // Stop coast-down smoothly returns to 0 RPM and holds resting phase without snapping to 0
        Pose pStop = pRelief;
        for (int t = 43; t <= 160; t++) {
            pStop = anim.update(t, 0.0, false, false, false);
        }
        assertEquals(VisualRegime.STOPPED, pStop.regime());
        assertEquals(0.0, pStop.visualRpm(), 1e-9);
        double restAngle = pStop.largeGearAngleRad();
        Pose pHold = anim.update(161.0, 0.0, false, false, false);
        assertEquals(restAngle, pHold.largeGearAngleRad(), 1e-9, "Stopped piston must hold resting angle");
        assertFalse(pHold.tdcExhaustA() || pHold.bdcExhaustB(), "Stopped piston must emit no exhaust");
    }
}
