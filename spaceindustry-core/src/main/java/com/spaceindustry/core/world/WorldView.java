package com.spaceindustry.core.world;

import com.spaceindustry.core.config.MaterialTier;

public interface WorldView {
    boolean isChunkLoaded(int chunkX, int chunkZ);

    default boolean isPosLoaded(VoxelPos pos) {
        return isChunkLoaded(pos.chunkX(), pos.chunkZ());
    }

    CellKind getCellKind(VoxelPos pos);

    MaterialTier getWallTier(VoxelPos pos);

    default boolean isUnclassifiedFallback(VoxelPos pos) {
        return false;
    }

    boolean isDoorOpen(VoxelPos pos);

    boolean isPrimaryDoorHalf(VoxelPos pos);

    Direction6 getHopperFacing(VoxelPos pos);

    double getGrilleOpening(VoxelPos pos);

    Direction6 getGrilleAxis(VoxelPos pos);

    DeviceRole getDeviceRole(VoxelPos pos);

    boolean isSkylightGlass(VoxelPos pos);

    boolean blocksSkyAbove(VoxelPos pos);

    int getMinBuildY();

    int getMaxBuildY();
}
