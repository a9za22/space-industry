package com.spaceindustry.core.steam;

import java.util.Objects;

/**
 * Geometry and topology specification of one steam loop branch coupled to the
 * room thermal network.
 *
 * <p>Room indices are room-array indices; {@code -1} disables the corresponding
 * coupling (an evaporator/condenser with no attached room does not exchange
 * heat with any room, and {@code pistonRoomIdx == -1} routes piston dissipation
 * to the external environment ledger as {@code qLossEnv}).</p>
 */
public record SteamBranchSpec(
        String loopId,
        int hotRoomIdx,
        int coldRoomIdx,
        int pistonRoomIdx,
        double plateArea,
        int condenserPipes,
        boolean openExhaust,
        double reliefSetpointKpa,
        SteamWorkRegime regime
) {
    public SteamBranchSpec {
        Objects.requireNonNull(loopId, "loopId");
        if (loopId.isBlank()) {
            throw new IllegalArgumentException("loopId must not be blank");
        }
        if (hotRoomIdx < -1) {
            throw new IllegalArgumentException("hotRoomIdx must be >= -1, got " + hotRoomIdx);
        }
        if (coldRoomIdx < -1) {
            throw new IllegalArgumentException("coldRoomIdx must be >= -1, got " + coldRoomIdx);
        }
        if (pistonRoomIdx < -1) {
            throw new IllegalArgumentException("pistonRoomIdx must be >= -1, got " + pistonRoomIdx);
        }
        if (!Double.isFinite(plateArea) || plateArea < 0.0) {
            throw new IllegalArgumentException("plateArea must be finite and >= 0, got " + plateArea);
        }
        if (condenserPipes < 0) {
            throw new IllegalArgumentException("condenserPipes must be >= 0, got " + condenserPipes);
        }
        if (Double.isNaN(reliefSetpointKpa) || Double.isInfinite(reliefSetpointKpa)) {
            throw new IllegalArgumentException("reliefSetpointKpa must be finite, got " + reliefSetpointKpa);
        }
        Objects.requireNonNull(regime, "regime");
    }
}