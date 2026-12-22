package com.spaceindustry.core.thermal;

public sealed interface ThermalEdge permits ThermalEdge.DirectGrille, ThermalEdge.OpenSharedDoor, ThermalEdge.DuctLink, ThermalEdge.ConductivePlate {
    int roomA();

    int roomB();

    static double clamp01(double value) {
        if (value <= 0.0) {
            return 0.0;
        }
        return Math.min(1.0, value);
    }

    record DirectGrille(int roomA, int roomB, double opening) implements ThermalEdge {
        public DirectGrille {
            opening = clamp01(opening);
        }
    }

    record OpenSharedDoor(int roomA, int roomB, int doorCount) implements ThermalEdge {
        public OpenSharedDoor {
            doorCount = Math.max(0, doorCount);
        }
    }

    record DuctLink(
            int roomA,
            int roomB,
            int length,
            double openingA,
            double openingB,
            double totalShellConductanceK,
            boolean valid
    ) implements ThermalEdge {
        public DuctLink {
            openingA = clamp01(openingA);
            openingB = clamp01(openingB);
            totalShellConductanceK = Math.max(0.0, totalShellConductanceK);
        }

        public double effectiveOpening(int maxLength) {
            if (!valid || length < 1 || length > maxLength) {
                return 0.0;
            }
            return Math.min(openingA, openingB);
        }
    }

    /**
     * Shared-interior-wall conductive plate coupling between two rooms. The
     * conductance is routed to this single edge by
     * {@code ConductivePlateAccounting} so each physical plate is counted once
     * globally.
     */
    record ConductivePlate(int roomA, int roomB, double conductance) implements ThermalEdge {
        public ConductivePlate {
            if (!Double.isFinite(conductance) || conductance < 0.0) {
                throw new IllegalArgumentException("conductance must be finite and >= 0, got " + conductance);
            }
        }
    }
}
