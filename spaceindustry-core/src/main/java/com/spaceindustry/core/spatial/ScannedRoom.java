package com.spaceindustry.core.spatial;

import com.spaceindustry.core.world.VoxelPos;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record ScannedRoom(
        RoomStatus status,
        Set<VoxelPos> voxels,
        VoxelPos minCoord,
        int totalInteriorFaces,
        int exposedFaces,
        double exposedConductance,
        int openExteriorDoors,
        int unclassifiedWallFaces,
        Map<VoxelPos, SkylightResult> bedSkylights,
        Map<VoxelPos, ClearanceResult> smelterClearances,
        Set<VoxelPos> burnerPositions,
        Set<VoxelPos> dryerPositions,
        List<String> diagnostics,
        int thermalMassBrickCount,
        Set<VoxelPos> fireboxPositions,
        Set<VoxelPos> evaporatorPositions,
        Set<VoxelPos> condenserPositions,
        Set<VoxelPos> pistonPositions,
        Set<VoxelPos> reliefValvePositions,
        Set<VoxelPos> hearthBedPositions,
        Set<VoxelPos> thermometerPositions,
        Set<VoxelPos> conductivePlateInteriorPositions,
        Set<VoxelPos> conductivePlateShellPositions,
        Map<VoxelPos, SkylightResult> farmlandSkylights
) {
    /**
     * Backward-compatible v0.4 constructor leaving all v0.5 component fields empty.
     */
    public ScannedRoom(
            RoomStatus status,
            Set<VoxelPos> voxels,
            VoxelPos minCoord,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance,
            int openExteriorDoors,
            int unclassifiedWallFaces,
            Map<VoxelPos, SkylightResult> bedSkylights,
            Map<VoxelPos, ClearanceResult> smelterClearances,
            Set<VoxelPos> burnerPositions,
            Set<VoxelPos> dryerPositions,
            List<String> diagnostics
    ) {
        this(status, voxels, minCoord, totalInteriorFaces, exposedFaces, exposedConductance,
                openExteriorDoors, unclassifiedWallFaces, bedSkylights, smelterClearances,
                burnerPositions, dryerPositions, diagnostics,
                0, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(),
                Set.of(), Set.of(), Map.of());
    }

    public static ScannedRoom simple(
            RoomStatus status,
            Set<VoxelPos> voxels,
            int totalInteriorFaces,
            int exposedFaces,
            double exposedConductance
    ) {
        VoxelPos min = voxels.stream().min(VoxelPos::compareTo).orElse(new VoxelPos(0, 0, 0));
        return new ScannedRoom(status, Set.copyOf(voxels), min, totalInteriorFaces, exposedFaces,
                exposedConductance, 0, 0, Map.of(), Map.of(), Set.of(), Set.of(), List.of());
    }
}
