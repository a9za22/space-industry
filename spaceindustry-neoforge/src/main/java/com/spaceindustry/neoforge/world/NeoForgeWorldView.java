package com.spaceindustry.neoforge.world;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.core.world.CellKind;
import com.spaceindustry.core.world.DeviceRole;
import com.spaceindustry.core.world.Direction6;
import com.spaceindustry.core.world.VoxelPos;
import com.spaceindustry.core.world.WorldView;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Read-only NeoForge 1.21.1 adapter implementing {@link WorldView}.
 * Strictly guards every lookup with {@link ServerLevel#isLoaded(BlockPos)} to prevent forced chunk loading.
 */
public final class NeoForgeWorldView implements WorldView {
    private final ServerLevel level;

    public NeoForgeWorldView(ServerLevel level) {
        this.level = level;
    }

    public static BlockPos toBlockPos(VoxelPos pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    public static VoxelPos toVoxelPos(BlockPos pos) {
        return new VoxelPos(pos.getX(), pos.getY(), pos.getZ());
    }

    public static Direction6 toDirection6(Direction dir) {
        return switch (dir) {
            case NORTH -> Direction6.NORTH;
            case SOUTH -> Direction6.SOUTH;
            case WEST -> Direction6.WEST;
            case EAST -> Direction6.EAST;
            case DOWN -> Direction6.DOWN;
            case UP -> Direction6.UP;
        };
    }

    @Override
    public boolean isChunkLoaded(int chunkX, int chunkZ) {
        return level.getChunkSource().hasChunk(chunkX, chunkZ);
    }

    private BlockState stateIfLoaded(VoxelPos pos) {
        BlockPos bp = toBlockPos(pos);
        if (!level.isLoaded(bp)) {
            return null;
        }
        return level.getBlockState(bp);
    }

    @Override
    public CellKind getCellKind(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return CellKind.NON_FULL_GAP;
        }
        if (state.isAir()) {
            return CellKind.INTERIOR_AIR;
        }
        Block block = state.getBlock();
        if (block == ModBlocks.BURNER_CORE.get()
                || block == ModBlocks.SMELTING_BENCH.get()
                || block == ModBlocks.BIOMASS_DRYER.get()
                || block == ModBlocks.CROP_BED.get()) {
            return CellKind.INTERIOR_DEVICE_OR_STORAGE;
        }
        if (block == ModBlocks.HEAT_GRILLE.get()) {
            return CellKind.GRILLE;
        }
        if (block == ModBlocks.THERMAL_DUCT.get()) {
            return CellKind.DUCT;
        }
        if (block instanceof HopperBlock) {
            Direction facing = state.getValue(HopperBlock.FACING);
            if (facing.getAxis().isHorizontal() && isEmbeddedInWall(pos, facing)) {
                return CellKind.HOPPER;
            }
            return CellKind.INTERIOR_DEVICE_OR_STORAGE;
        }
        if (block instanceof DoorBlock || block instanceof TrapDoorBlock) {
            return CellKind.DOOR;
        }
        if (MaterialClassifier.isFullGlassBlock(state)) {
            return CellKind.SOLID_WALL;
        }
        if (isStorageContainer(pos, state)) {
            return CellKind.INTERIOR_DEVICE_OR_STORAGE;
        }
        BlockPos bp = toBlockPos(pos);
        if (state.isCollisionShapeFullBlock(level, bp)) {
            return CellKind.SOLID_WALL;
        }
        return CellKind.NON_FULL_GAP;
    }

    private boolean isEmbeddedInWall(VoxelPos pos, Direction facing) {
        Direction6 f6 = toDirection6(facing);
        for (Direction6 perp : f6.perpendiculars()) {
            BlockPos bp = toBlockPos(pos.offset(perp));
            if (!level.isLoaded(bp)) {
                return false;
            }
            BlockState s = level.getBlockState(bp);
            if (!MaterialClassifier.isFullGlassBlock(s) && !s.isCollisionShapeFullBlock(level, bp)) {
                return false;
            }
        }
        return true;
    }

    private boolean isStorageContainer(VoxelPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.BARREL || block == Blocks.CHEST || block == Blocks.TRAPPED_CHEST) {
            return true;
        }
        BlockEntity be = level.getBlockEntity(toBlockPos(pos));
        return be instanceof Container;
    }

    @Override
    public MaterialTier getWallTier(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return MaterialTier.T2;
        }
        return MaterialClassifier.classify(state).tier();
    }

    @Override
    public boolean isUnclassifiedFallback(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return false;
        }
        return MaterialClassifier.classify(state).unclassifiedFallback();
    }

    @Override
    public boolean isDoorOpen(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return false;
        }
        if (state.hasProperty(BlockStateProperties.OPEN)) {
            return state.getValue(BlockStateProperties.OPEN);
        }
        return false;
    }

    @Override
    public boolean isPrimaryDoorHalf(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return false;
        }
        if (state.getBlock() instanceof DoorBlock && state.hasProperty(DoorBlock.HALF)) {
            return state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
        }
        return state.getBlock() instanceof TrapDoorBlock;
    }

    @Override
    public Direction6 getHopperFacing(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state != null && state.getBlock() instanceof HopperBlock) {
            return toDirection6(state.getValue(HopperBlock.FACING));
        }
        return Direction6.DOWN;
    }

    @Override
    public double getGrilleOpening(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return 0.0;
        }
        return HeatGrilleBlock.getOpeningFraction(state);
    }

    @Override
    public Direction6 getGrilleAxis(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state != null && state.getBlock() instanceof HeatGrilleBlock) {
            return toDirection6(state.getValue(HeatGrilleBlock.FACING));
        }
        return Direction6.EAST;
    }

    @Override
    public DeviceRole getDeviceRole(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return DeviceRole.NONE;
        }
        Block block = state.getBlock();
        if (block == ModBlocks.BURNER_CORE.get()) {
            return DeviceRole.BURNER;
        }
        if (block == ModBlocks.SMELTING_BENCH.get()) {
            return DeviceRole.SMELTER;
        }
        if (block == ModBlocks.BIOMASS_DRYER.get()) {
            return DeviceRole.DRYER;
        }
        if (block == ModBlocks.CROP_BED.get()) {
            return DeviceRole.CROP_BED;
        }
        if (block instanceof HopperBlock) {
            return DeviceRole.HOPPER;
        }
        if (isStorageContainer(pos, state)) {
            return DeviceRole.STORAGE;
        }
        return DeviceRole.NONE;
    }

    @Override
    public boolean isSkylightGlass(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        return state != null && MaterialClassifier.isSkylightGlass(state);
    }

    @Override
    public boolean blocksSkyAbove(VoxelPos pos) {
        BlockState state = stateIfLoaded(pos);
        if (state == null) {
            return true;
        }
        return !state.isAir() && !state.is(Blocks.BARRIER) && !MaterialClassifier.isSkylightGlass(state);
    }

    @Override
    public int getMinBuildY() {
        return level.getMinBuildHeight();
    }

    @Override
    public int getMaxBuildY() {
        return level.getMaxBuildHeight() - 1;
    }
}
