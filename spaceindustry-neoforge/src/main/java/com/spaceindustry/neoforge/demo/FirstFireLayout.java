package com.spaceindustry.neoforge.demo;

import com.spaceindustry.neoforge.registry.ModBlocks;
import com.spaceindustry.neoforge.registry.ModItems;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.spaceindustry.neoforge.world.NeoForgeWorldView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

import java.util.List;

/** Coordinates relative to the north-west floor corner in section 7. */
record FirstFireLayout(ServerLevel level, BlockPos origin) {
    private static final int ROOF_LADDER_X = 13;
    private static final int ROOF_LADDER_Z = 1;

    BlockPos burner() {
        return origin.offset(5, 1, 3);
    }

    String obstruction() {
        BlockPos min = origin.west();
        BlockPos max = origin.offset(13, 5, 6);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.isLoaded(pos) || !level.isEmptyBlock(pos)) {
                return "请找一片已加载的空地。受阻位置 " + pos.toShortString();
            }
        }
        if (!level.getEntities(null, new AABB(min).minmax(new AABB(max))).isEmpty()) {
            return "场地内有实体，请先腾空。";
        }
        BlockPos exitMin = origin.offset(ROOF_LADDER_X - 1, 6, ROOF_LADDER_Z);
        BlockPos exitMax = origin.offset(ROOF_LADDER_X, 7, ROOF_LADDER_Z);
        for (BlockPos pos : BlockPos.betweenClosed(exitMin, exitMax)) {
            if (!level.isInWorldBounds(pos) || !level.isEmptyBlock(pos)) {
                return "东侧屋顶梯子出口需要净空。受阻位置 " + pos.toShortString();
            }
        }
        if (!level.getEntities(null, new AABB(exitMin).minmax(new AABB(exitMax))).isEmpty()) {
            return "东侧屋顶梯子出口有实体，请先腾空。";
        }
        var view = new NeoForgeWorldView(level);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(8, 6, 1),
                origin.offset(11, level.getMaxBuildHeight() - 1 - origin.getY(), 5))) {
            if (view.blocksSkyAbove(NeoForgeWorldView.toVoxelPos(pos))) {
                return "温室上方需要净空。遮挡位置 " + pos.toShortString();
            }
        }
        return null;
    }

    void build() {
        for (int x = 0; x <= 12; x++) {
            for (int y = 0; y <= 5; y++) {
                for (int z = 0; z <= 6; z++) {
                    if (x == 0 || x == 6 || x == 12 || y == 0 || y == 5 || z == 0 || z == 6) {
                        boolean glass = y == 5 && x >= 8 && x <= 11 && z >= 1 && z <= 5;
                        put(x, y, z, glass ? Blocks.GLASS : Blocks.BRICKS);
                    }
                }
            }
        }
        door(0, Direction.EAST);
        door(12, Direction.WEST);
        for (int y = 0; y <= 5; y++) {
            level.setBlock(origin.offset(ROOF_LADDER_X, y, ROOF_LADDER_Z),
                    Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.EAST),
                    Block.UPDATE_CLIENTS);
        }
        for (int z : new int[]{2, 4}) {
            put(2, 4, z, Blocks.BARREL);
            hopper(2, 3, z, Direction.DOWN);
            put(2, 2, z, ModBlocks.SMELTING_BENCH.get());
            hopper(2, 1, z, Direction.EAST);
            put(3, 1, z, Blocks.BARREL);
        }
        put(5, 3, 3, Blocks.BARREL);
        hopper(5, 2, 3, Direction.DOWN);
        put(5, 1, 3, ModBlocks.BURNER_CORE.get());
        put(6, 2, 4, ModBlocks.HEAT_GRILLE.get());
        hopper(6, 1, 3, Direction.WEST);
        put(7, 1, 3, Blocks.BARREL);
        put(7, 2, 3, ModBlocks.BIOMASS_DRYER.get());
        for (int z = 1; z <= 5; z++) {
            hopper(7, 3, z, z < 3 ? Direction.SOUTH : z > 3 ? Direction.NORTH : Direction.DOWN);
            if (z % 2 == 1) {
                for (int x = 8; x <= 9; x++) {
                    put(x, 4, z, ModBlocks.CROP_BED.get());
                    hopper(x, 3, z, Direction.WEST);
                }
            }
        }
        supplies(0, new ItemStack(Items.RAW_IRON, 8), new ItemStack(Items.COAL, 6),
                new ItemStack(Items.WHEAT_SEEDS, 6), new ItemStack(ModItems.ENGINEERING_ANALYZER.get()),
                new ItemStack(Items.HOPPER, 2), new ItemStack(Items.STONE_PICKAXE),
                new ItemStack(Items.BRICKS, 6), new ItemStack(Items.GLASS, 6));
        supplies(6, new ItemStack(Items.RAW_IRON, 24), new ItemStack(Items.COAL, 8));
        RoomWorldManager.get(level).forceRescan(List.of(burner(), origin.offset(7, 2, 3)));
    }

    private void put(int x, int y, int z, Block block) {
        level.setBlock(origin.offset(x, y, z), block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private void door(int x, Direction facing) {
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, facing);
        level.setBlock(origin.offset(x, 1, 3), lower, Block.UPDATE_CLIENTS);
        level.setBlock(origin.offset(x, 2, 3), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
    }

    private void hopper(int x, int y, int z, Direction facing) {
        level.setBlock(origin.offset(x, y, z), Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing),
                Block.UPDATE_CLIENTS);
    }

    private void supplies(int z, ItemStack... items) {
        put(-1, 0, z, Blocks.BARREL);
        Container barrel = (Container) level.getBlockEntity(origin.offset(-1, 0, z));
        for (int slot = 0; slot < items.length; slot++) {
            barrel.setItem(slot, items[slot]);
        }
    }
}
