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
        List<String> diagnostics
) {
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
