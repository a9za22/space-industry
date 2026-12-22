package com.spaceindustry.neoforge.network;

import java.util.Objects;

/**
 * Pure dirty-threshold filter for the bandwidth-capped client visual sync
 * contract (design §6.1).
 *
 * <p>A payload is emitted only when at least one of the following holds:</p>
 * <ul>
 *   <li>{@code |ΔT| >= 0.5 °C}</li>
 *   <li>{@code |ΔP| >= 2.0 kPa}</li>
 *   <li>{@code |ΔRPM| >= 1.0}</li>
 *   <li>a discrete flag flips ({@code dryBurn}, {@code reliefActive},
 *       {@code surging}, {@code heatStress}, {@code frozen}), the regime or
 *       room status changes, or the relief setpoint changes.</li>
 * </ul>
 *
 * <p>The first sample for an entity always emits ({@code previous == null}).
 * The helper is deliberately free of Minecraft/client types so it can be
 * exercised directly by {@code T17SteamLoopIntegrationGameTests} without
 * packet mocks.</p>
 */
public final class VisualSyncFilter {
    public static final double TEMP_THRESHOLD_C = 0.5;
    public static final double PRESSURE_THRESHOLD_KPA = 2.0;
    public static final double RPM_THRESHOLD = 1.0;
    public static final double SETPOINT_EPSILON_KPA = 1e-6;
    private static final double EPSILON = 1e-12;

    private VisualSyncFilter() {
    }

    /**
     * Snapshot of one room used by the room dirty filter and client cache.
     */
    public record RoomSample(
            double tempC,
            boolean heatStress,
            boolean frozen,
            String status
    ) {
        public RoomSample {
            status = status == null ? "" : status;
        }
    }

    /**
     * Snapshot of one steam loop used by the loop dirty filter, client cache,
     * Flywheel visuals, particles and audio.
     */
    public record LoopSample(
            double pHighKpa,
            double pLowKpa,
            double rpm,
            double suOutput,
            boolean dryBurn,
            boolean reliefActive,
            boolean surging,
            boolean heatStress,
            boolean frozen,
            String regime,
            double reliefSetpointKpa,
            double hotRoomTempC,
            double coldRoomTempC
    ) {
        public LoopSample {
            regime = regime == null ? "" : regime;
        }

        public double deltaPKpa() {
            return Math.max(0.0, pHighKpa - pLowKpa);
        }
    }

    public static boolean shouldEmit(RoomSample previous, RoomSample current) {
        return shouldEmitRoom(previous, current);
    }

    public static boolean shouldEmit(LoopSample previous, LoopSample current) {
        return shouldEmitLoop(previous, current);
    }

    public static boolean shouldEmitRoom(RoomSample previous, RoomSample current) {
        if (current == null) {
            return false;
        }
        if (previous == null) {
            return true;
        }
        if (deltaAtLeast(previous.tempC(), current.tempC(), TEMP_THRESHOLD_C)) {
            return true;
        }
        if (previous.heatStress() != current.heatStress()) {
            return true;
        }
        if (previous.frozen() != current.frozen()) {
            return true;
        }
        return !Objects.equals(previous.status(), current.status());
    }

    public static boolean shouldEmitLoop(LoopSample previous, LoopSample current) {
        if (current == null) {
            return false;
        }
        if (previous == null) {
            return true;
        }
        if (deltaAtLeast(previous.pHighKpa(), current.pHighKpa(), PRESSURE_THRESHOLD_KPA)) {
            return true;
        }
        if (deltaAtLeast(previous.pLowKpa(), current.pLowKpa(), PRESSURE_THRESHOLD_KPA)) {
            return true;
        }
        if (deltaAtLeast(previous.rpm(), current.rpm(), RPM_THRESHOLD)) {
            return true;
        }
        if (deltaAtLeast(previous.hotRoomTempC(), current.hotRoomTempC(), TEMP_THRESHOLD_C)) {
            return true;
        }
        if (deltaAtLeast(previous.coldRoomTempC(), current.coldRoomTempC(), TEMP_THRESHOLD_C)) {
            return true;
        }
        if (previous.dryBurn() != current.dryBurn()) {
            return true;
        }
        if (previous.reliefActive() != current.reliefActive()) {
            return true;
        }
        if (previous.surging() != current.surging()) {
            return true;
        }
        if (previous.heatStress() != current.heatStress()) {
            return true;
        }
        if (previous.frozen() != current.frozen()) {
            return true;
        }
        if (!Objects.equals(previous.regime(), current.regime())) {
            return true;
        }
        return Math.abs(previous.reliefSetpointKpa() - current.reliefSetpointKpa()) > SETPOINT_EPSILON_KPA;
    }

    private static boolean deltaAtLeast(double previous, double current, double threshold) {
        if (Double.isNaN(previous) || Double.isNaN(current)
                || Double.isInfinite(previous) || Double.isInfinite(current)) {
            return true;
        }
        return Math.abs(previous - current) + EPSILON >= threshold;
    }
}
