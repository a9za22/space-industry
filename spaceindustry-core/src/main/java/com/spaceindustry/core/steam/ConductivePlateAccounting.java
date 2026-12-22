package com.spaceindustry.core.steam;

/**
 * Mutually exclusive accounting channels for a conductive plate: a plate on a
 * shared interior wall strengthens inter-room conductance, while a plate on an
 * exterior shell only increases envelope loss to the environment.
 *
 * <p>{@link #split(double)} guarantees that a plate's conductance is routed to
 * exactly one channel so it can never be double-counted between an inter-room
 * thermal edge and exterior environmental loss.</p>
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
     * Classifies a plate from its location flags, rejecting a plate claimed by
     * both an interior wall and an exterior shell simultaneously.
     */
    public static ConductivePlateAccounting classify(boolean separatesTwoClosedRooms, boolean facesExterior) {
        if (separatesTwoClosedRooms && facesExterior) {
            throw new IllegalArgumentException(
                    "conductive plate cannot be both SHARED_INTERIOR_WALL and EXTERIOR_SHELL");
        }
        if (separatesTwoClosedRooms) {
            return SHARED_INTERIOR_WALL;
        }
        if (facesExterior) {
            return EXTERIOR_SHELL;
        }
        throw new IllegalArgumentException("conductive plate is neither on a shared interior wall nor an exterior shell");
    }

    public record PlateSplit(double interiorConductanceUPerC, double exteriorEnvConductanceUPerC) {
    }
}