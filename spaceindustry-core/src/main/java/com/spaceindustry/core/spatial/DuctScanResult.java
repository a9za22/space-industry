package com.spaceindustry.core.spatial;

import com.spaceindustry.core.world.VoxelPos;

import java.util.List;

public record DuctScanResult(
        boolean valid,
        VoxelPos grilleA,
        VoxelPos grilleB,
        String roomAId,
        String roomBId,
        List<VoxelPos> ductCells,
        int length,
        double totalShellConductanceK,
        String errorReason,
        VoxelPos faultPos
) {
}
