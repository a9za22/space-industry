package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.block.ThermalDuctBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SpaceIndustryMod.MOD_ID);

    public static final DeferredBlock<HeatGrilleBlock> HEAT_GRILLE = BLOCKS.register(
            "heat_grille",
            () -> new HeatGrilleBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

    public static final DeferredBlock<ThermalDuctBlock> THERMAL_DUCT = BLOCKS.register(
            "thermal_duct",
            () -> new ThermalDuctBlock(BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.METAL))
    );

    private ModBlocks() {
    }
}
