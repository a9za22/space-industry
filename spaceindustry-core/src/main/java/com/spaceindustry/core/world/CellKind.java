package com.spaceindustry.core.world;

public enum CellKind {
    INTERIOR_AIR,
    INTERIOR_DEVICE_OR_STORAGE,
    SOLID_WALL,
    DOOR,
    GRILLE,
    DUCT,
    HOPPER,
    NON_FULL_GAP;

    public boolean isPassableInterior() {
        return this == INTERIOR_AIR || this == INTERIOR_DEVICE_OR_STORAGE || this == NON_FULL_GAP;
    }

    public boolean isRoomVoxelCandidate() {
        return this == INTERIOR_AIR || this == INTERIOR_DEVICE_OR_STORAGE;
    }
}
