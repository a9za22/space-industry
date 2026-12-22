package com.spaceindustry.neoforge.compat.create;

import com.spaceindustry.core.steam.SteamLoopState;
import com.spaceindustry.core.steam.SteamWorkRegime;

/**
 * Pure adapter translating committed steam-loop metrics into Create kinetic
 * source values.
 *
 * <p>Create multiplies the reported base capacity by {@code |RPM|} via
 * {@code KineticNetwork.getActualCapacityOf}, so the piston reports
 * {@code baseCap = (RPM > 0) ? SU_output / |RPM| : 0}. Zero RPM (stall,
 * back-driven, frozen loop or zero {@code deltaP}) always reports zero speed
 * and zero capacity to avoid division by zero and capacity amplification.</p>
 */
public final class SteamKineticAdapter {
    private SteamKineticAdapter() {
    }

    public static float generatedSpeed(SteamWorkRegime regime, double rpmTarget, boolean available) {
        if (!available || regime == null) {
            return 0.0f;
        }
        if (regime == SteamWorkRegime.OVERLOAD_STALL || regime == SteamWorkRegime.BACK_DRIVEN) {
            return 0.0f;
        }
        if (!Double.isFinite(rpmTarget) || rpmTarget <= 0.0) {
            return 0.0f;
        }
        return (float) rpmTarget;
    }

    public static float baseCapacity(SteamWorkRegime regime, double suOutput, double rpmTarget, boolean available) {
        float speed = generatedSpeed(regime, rpmTarget, available);
        if (speed <= 0.0f) {
            return 0.0f;
        }
        if (!Double.isFinite(suOutput) || suOutput <= 0.0) {
            return 0.0f;
        }
        double capacity = SteamLoopState.computeBaseCapacity(suOutput, speed);
        if (!Double.isFinite(capacity) || capacity < 0.0) {
            return 0.0f;
        }
        return (float) capacity;
    }
}
