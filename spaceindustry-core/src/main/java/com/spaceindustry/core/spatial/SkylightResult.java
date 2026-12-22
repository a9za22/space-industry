package com.spaceindustry.core.spatial;

import com.spaceindustry.core.world.VoxelPos;

public record SkylightResult(
        VoxelPos bedPos,
        boolean seesSky,
        double multiplier,
        String reason,
        VoxelPos blockerPos
) {
}
