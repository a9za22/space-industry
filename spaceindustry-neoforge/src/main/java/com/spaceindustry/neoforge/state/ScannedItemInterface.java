package com.spaceindustry.neoforge.state;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.actors.psi.PortableItemInterfaceBlockEntity;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumMap;
import java.util.Map;

/** One verified Create item dock in a closed room. Never persisted or used across rescans. */
record ScannedItemInterface(PortableItemInterfaceBlockEntity entity, BlockState state,
                            Map<Direction, BlockState> neighbors) {
    static ScannedItemInterface capture(ServerLevel level, BlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        // Only use an existing entity. A missing or pending BE is not evidence of a stable dock.
        if (chunk == null || !(chunk.getBlockEntities().get(pos) instanceof PortableItemInterfaceBlockEntity dock)
                || dock.isRemoved()) {
            return null;
        }
        BlockState state = chunk.getBlockState(pos);
        if (!AllBlocks.PORTABLE_STORAGE_INTERFACE.has(state) || dock.getBlockState() != state) {
            return null;
        }
        var neighbors = new EnumMap<Direction, BlockState>(Direction.class);
        for (Direction side : Direction.values()) {
            BlockState adjacent = NeoForgeWorldView.stateIfLoaded(level, pos.relative(side));
            if (adjacent == null) {
                return null;
            }
            neighbors.put(side, adjacent);
        }
        return new ScannedItemInterface(dock, state, Map.copyOf(neighbors));
    }

    boolean matches(ServerLevel level, BlockPos pos, BlockState notifiedState) {
        if (notifiedState != state || entity.isRemoved() || entity.getBlockState() != state) {
            return false;
        }
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null || chunk.getBlockState(pos) != state || chunk.getBlockEntities().get(pos) != entity) {
            return false;
        }
        for (var entry : neighbors.entrySet()) {
            BlockPos adjacent = pos.relative(entry.getKey());
            if (NeoForgeWorldView.stateIfLoaded(level, adjacent) != entry.getValue()) {
                return false;
            }
        }
        return true;
    }
}
