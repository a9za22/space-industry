package com.spaceindustry.core.steam;

import com.spaceindustry.core.spatial.ScannedRoom;
import com.spaceindustry.core.world.VoxelPos;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Mutually exclusive accounting channels for a conductive plate: a plate on a
 * shared interior wall strengthens inter-room conductance, while a plate on an
 * exterior shell only increases envelope loss to the environment.
 *
 * <p>{@link #split(double)} guarantees that a plate's conductance is routed to
 * exactly one channel so it can never be double-counted between an inter-room
 * thermal edge and exterior environmental loss.</p>
 *
 * <p>{@link #classifyNetworkPlates(Collection)} keys every physical plate in
 * a scanned room network once by {@link VoxelPos}, so a plate reported by two
 * or three bordering rooms is counted exactly once.</p>
 */
public enum ConductivePlateAccounting {
    SHARED_INTERIOR_WALL,
    EXTERIOR_SHELL;

    public boolean contributesToInteriorConductance() {
        return this == SHARED_INTERIOR_WALL;
    }

    public boolean contributesToExteriorEnvLoss() {
        return this == EXTERIOR_SHELL;
    }

    /**
     * Routes a plate conductance to exactly one thermal channel: the returned
     * split always has one zero channel and the other equal to the input.
     */
    public PlateSplit split(double plateConductance) {
        if (!Double.isFinite(plateConductance) || plateConductance < 0.0) {
            throw new IllegalArgumentException(
                    "plateConductance must be finite and >= 0, got " + plateConductance);
        }
        return this == SHARED_INTERIOR_WALL
                ? new PlateSplit(plateConductance, 0.0)
                : new PlateSplit(0.0, plateConductance);
    }

    /**
     * Classifies a plate from its location flags using the same global
     * interior-precedence rule as {@code RoomScanner}: a plate that separates
     * two closed rooms is a {@link #SHARED_INTERIOR_WALL}, even when the same
     * block also touches the exterior at a corner or junction. Only a plate that
     * does not separate two closed rooms and faces the exterior is an
     * {@link #EXTERIOR_SHELL}.
     */
    public static ConductivePlateAccounting classify(boolean separatesTwoClosedRooms, boolean facesExterior) {
        if (separatesTwoClosedRooms) {
            return SHARED_INTERIOR_WALL;
        }
        if (facesExterior) {
            return EXTERIOR_SHELL;
        }
        throw new IllegalArgumentException("conductive plate is neither on a shared interior wall nor an exterior shell");
    }

    /**
     * Classifies every physical conductive plate across scanned rooms, keyed
     * once by {@link VoxelPos}. Shared interior walls take precedence over
     * exterior shell claims, so 2-room shared plates and 3-room junction plates
     * are counted strictly once. Floor/interior plates appear in neither scanned
     * room channel and are therefore excluded from both channels.
     */
    public static Map<VoxelPos, ConductivePlateAccounting> classifyNetworkPlates(
            Collection<ScannedRoom> rooms) {
        Objects.requireNonNull(rooms, "rooms");
        Map<VoxelPos, ConductivePlateAccounting> plates = new LinkedHashMap<>();
        for (ScannedRoom room : rooms) {
            Objects.requireNonNull(room, "room");
            for (VoxelPos shellPos : room.conductivePlateShellPositions()) {
                plates.putIfAbsent(shellPos, EXTERIOR_SHELL);
            }
            for (VoxelPos interiorPos : room.conductivePlateInteriorPositions()) {
                plates.put(interiorPos, SHARED_INTERIOR_WALL);
            }
        }
        return Collections.unmodifiableMap(plates);
    }

    public record PlateSplit(double interiorConductanceUPerC, double exteriorEnvConductanceUPerC) {
    }
}
