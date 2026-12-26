package com.spaceindustry.neoforge.event;

import com.simibubi.create.content.kinetics.fan.EncasedFanBlock;
import com.spaceindustry.neoforge.compat.create.fan.ThermalAirCurrentAdapter;
import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

public final class RoomEventHandlers {
    private RoomEventHandlers() {
    }

    public static void onLevelTickPost(LevelTickEvent.Post event) {
        if (!event.getLevel().isClientSide() && event.getLevel() instanceof ServerLevel serverLevel) {
            RoomWorldManager.get(serverLevel).tick();
        }
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            if (event.getState().getBlock() instanceof EncasedFanBlock) {
                ThermalAirCurrentAdapter.invalidateCandidates(serverLevel);
            }
            RoomWorldManager.get(serverLevel).onBlockChanged(event.getPos());
        }
    }

    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            Block placed = event.getPlacedBlock().getBlock();
            if (placed instanceof EncasedFanBlock) {
                ThermalAirCurrentAdapter.invalidateCandidates(serverLevel);
            }
            if (placed == ModBlocks.THERMAL_LOUVER.get() || placed == ModBlocks.THERMAL_DUCT.get()) {
                RoomWorldManager.get(serverLevel).onAnchorPlaced(event.getPos());
            } else {
                RoomWorldManager.get(serverLevel).onBlockChanged(event.getPos());
            }
        }
    }

    public static void onMultiPlace(BlockEvent.EntityMultiPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            RoomWorldManager.get(serverLevel).onBlockChanged(event.getPos());
        }
    }

    public static void onNeighborNotify(BlockEvent.NeighborNotifyEvent event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            if (event.getState().getBlock() instanceof CropBlock
                    && serverLevel.getBlockState(event.getPos().below()).getBlock() instanceof FarmBlock) {
                return;
            }
            if (event.getState().getBlock() instanceof EncasedFanBlock) {
                ThermalAirCurrentAdapter.invalidateCandidates(serverLevel);
            }
            RoomWorldManager.get(serverLevel).onNeighborNotify(event.getPos(), event.getState());
        }
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            ThermalAirCurrentAdapter.invalidateCandidates(serverLevel);
            RoomWorldManager.get(serverLevel).onChunkLoad(event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }

    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            RoomWorldManager.get(serverLevel).onChunkUnload(event.getChunk().getPos().x, event.getChunk().getPos().z);
        }
    }

    public static void onChunkWatchSent(ChunkWatchEvent.Sent event) {
        RoomWorldManager.get(event.getLevel()).sendVisualSnapshotsForChunk(event.getPlayer(), event.getPos());
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel serverLevel) {
            ThermalAirCurrentAdapter.evictLevel(serverLevel);
            RoomWorldManager.evictLevel(serverLevel);
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        RoomWorldManager.clearCache();
    }
}
