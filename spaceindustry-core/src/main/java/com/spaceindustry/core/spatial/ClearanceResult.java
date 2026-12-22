package com.spaceindustry.core.spatial;

import com.spaceindustry.core.world.VoxelPos;

public record ClearanceResult(
        VoxelPos smelterPos,
        boolean ok,
        VoxelPos blockerPos
) {
}
