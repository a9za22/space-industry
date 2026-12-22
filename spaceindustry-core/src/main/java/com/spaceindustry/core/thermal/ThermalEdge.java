package com.spaceindustry.core.thermal;

public sealed interface ThermalEdge permits ThermalEdge.DirectGrille, ThermalEdge.OpenSharedDoor, ThermalEdge.DuctLink {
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
}
