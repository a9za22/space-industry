package com.spaceindustry.neoforge.world;

import com.spaceindustry.core.config.MaterialTier;
import com.spaceindustry.neoforge.block.ThermalDuctBlock;
import com.spaceindustry.neoforge.block.components.CondenserBankBlock;
import com.spaceindustry.neoforge.block.components.ConductivePlateBlock;
import com.spaceindustry.neoforge.block.components.EvaporatorCasingBlock;
import com.spaceindustry.neoforge.block.components.FireboxGrateBlock;
import com.spaceindustry.neoforge.block.components.PressureReliefValveBlock;
import com.spaceindustry.neoforge.block.components.SteamPistonBlock;
import com.spaceindustry.neoforge.block.components.ThermalLouverBlock;
import com.spaceindustry.neoforge.block.components.WallThermometerBlock;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Maps Minecraft 1.21.1 blocks to Demo v0.4 §5.2 conductance tiers and §4.2 skylight rules.
 */
public final class MaterialClassifier {
    public record Classification(MaterialTier tier, boolean unclassifiedFallback) {
    }

    private MaterialClassifier() {
    }

    public static Classification classify(BlockState state) {
        Block block = state.getBlock();
        if (block instanceof FireboxGrateBlock) {
            return new Classification(MaterialTier.T2, false);
        }
        if (block instanceof ConductivePlateBlock
                || block instanceof ThermalLouverBlock
                || block instanceof EvaporatorCasingBlock
                || block instanceof SteamPistonBlock
                || block instanceof PressureReliefValveBlock
                || block instanceof CondenserBankBlock
                || block instanceof WallThermometerBlock
                || block instanceof ThermalDuctBlock) {
            return new Classification(MaterialTier.T4, false);
        }
        if (block instanceof DoorBlock || block instanceof TrapDoorBlock) {
            return new Classification(MaterialTier.T3, false);
        }
        if (isT1(state, block)) {
            return new Classification(MaterialTier.T1, false);
        }
        if (isT4(state, block)) {
            return new Classification(MaterialTier.T4, false);
        }
        if (isKnownT2(state, block)) {
            return new Classification(MaterialTier.T2, false);
        }
        // Unclassified full solid blocks default to T2 and trigger analyzer hint
        return new Classification(MaterialTier.T2, true);
    }

    private static boolean isT1(BlockState state, Block block) {
        return block == Blocks.BRICKS
                || state.is(BlockTags.STONE_BRICKS)
                || block == Blocks.DEEPSLATE_BRICKS
                || block == Blocks.DEEPSLATE_TILES
                || block == Blocks.CRACKED_DEEPSLATE_BRICKS
                || block == Blocks.CRACKED_DEEPSLATE_TILES
                || block == Blocks.CHISELED_DEEPSLATE
                || state.is(BlockTags.TERRACOTTA)
                || state.is(BlockTags.WOOL);
    }

    private static boolean isKnownT2(BlockState state, Block block) {
        return block == Blocks.COBBLESTONE
                || block == Blocks.COBBLED_DEEPSLATE
                || block == Blocks.ANDESITE
                || block == Blocks.POLISHED_ANDESITE
                || state.is(BlockTags.LOGS)
                || state.is(BlockTags.PLANKS);
    }

    private static boolean isT4(BlockState state, Block block) {
        return isSkylightGlass(state)
                || block == Blocks.TINTED_GLASS
                || block == Blocks.IRON_BLOCK
                || block == Blocks.GOLD_BLOCK
                || block == Blocks.COPPER_BLOCK
                || block == Blocks.EXPOSED_COPPER
                || block == Blocks.WEATHERED_COPPER
                || block == Blocks.OXIDIZED_COPPER
                || block == Blocks.WAXED_COPPER_BLOCK
                || block == Blocks.WAXED_EXPOSED_COPPER
                || block == Blocks.WAXED_WEATHERED_COPPER
                || block == Blocks.WAXED_OXIDIZED_COPPER
                || block == Blocks.NETHERITE_BLOCK
                || block == Blocks.RAW_IRON_BLOCK
                || block == Blocks.RAW_GOLD_BLOCK
                || block == Blocks.RAW_COPPER_BLOCK;
    }

    public static boolean isSkylightGlass(BlockState state) {
        return state.is(Blocks.GLASS) || state.getBlock() instanceof StainedGlassBlock;
    }

    public static boolean isFullGlassBlock(BlockState state) {
        return isSkylightGlass(state) || state.is(Blocks.TINTED_GLASS);
    }
}
