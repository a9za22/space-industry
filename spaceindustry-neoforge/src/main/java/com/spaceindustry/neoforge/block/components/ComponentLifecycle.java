package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.core.spatial.RoomStatus;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Shared one-shot teardown and room-lookup helpers for Phase-1 components.
 *
 * <p>Every component block routes {@code onRemove} through
 * {@link #onBlockRemoved}; the same path is taken when a piston pushes the block
 * or a Create contraption picks it up (both re-enter block removal). Teardown
 * invalidates capabilities, notifies {@link RoomWorldManager} to freeze the
 * affected loop, and calls the BE's {@link Teardownable#teardownOnce()} exactly
 * once. No port teardown ever drops or mutates whole-loop mass.</p>
 */
public final class ComponentLifecycle {
    private ComponentLifecycle() {
    }

    public interface Teardownable {
        void teardownOnce();

        default List<ItemStack> teardownDrops() {
            return List.of();
        }
    }

    public static void onBlockRemoved(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (state.is(newState.getBlock())) {
            // Same blockstate family change (e.g. BLACKBODY_LEVEL update): not a teardown.
            return;
        }
        if (!(level instanceof ServerLevel server)) {
            return;
        }
        BlockEntity be = server.getBlockEntity(pos);
        if (be instanceof Teardownable teardownable) {
            teardownable.teardownOnce();
            for (ItemStack stack : teardownable.teardownDrops()) {
                if (stack != null && !stack.isEmpty()) {
                    Block.popResource(server, pos, stack);
                }
            }
        }
        server.invalidateCapabilities(pos);
        RoomWorldManager.get(server).onBlockChanged(pos);
    }

    public static RoomWorldManager.RuntimeRoom findRoom(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel server)) {
            return null;
        }
        RoomWorldManager mgr = RoomWorldManager.get(server);
        RoomWorldManager.RuntimeRoom room = mgr.roomAt(pos);
        if (room != null) {
            return room;
        }
        for (Direction dir : Direction.values()) {
            RoomWorldManager.RuntimeRoom neighbour = mgr.roomAt(pos.relative(dir));
            if (neighbour != null && neighbour.status == RoomStatus.CLOSED) {
                return neighbour;
            }
        }
        return null;
    }

    public static double roomTempC(Level level, BlockPos pos) {
        if (level != null && level.isClientSide) {
            return ClientVisualSyncHandler.roomTempC(
                    level.dimension(), pos, SimParams.defaults().ambientTempC());
        }
        RoomWorldManager.RuntimeRoom room = findRoom(level, pos);
        if (room != null) {
            return room.lastTempC;
        }
        return SimParams.defaults().ambientTempC();
    }
}
