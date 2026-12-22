package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.BiomassDryerBlock;
import com.spaceindustry.neoforge.block.BurnerCoreBlock;
import com.spaceindustry.neoforge.block.CropBedBlock;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.block.SmeltingBenchBlock;
import com.spaceindustry.neoforge.block.ThermalDuctBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SpaceIndustryMod.MOD_ID);

    public static final DeferredBlock<BurnerCoreBlock> BURNER_CORE = BLOCKS.register(
            "burner_core",
            () -> new BurnerCoreBlock(BlockBehaviour.Properties.of().strength(3.0f).sound(SoundType.METAL).lightLevel(s -> 10))
    );

    public static final DeferredBlock<SmeltingBenchBlock> SMELTING_BENCH = BLOCKS.register(
            "smelting_bench",
            () -> new SmeltingBenchBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.STONE))
    );

    public static final DeferredBlock<CropBedBlock> CROP_BED = BLOCKS.register(
            "crop_bed",
            () -> new CropBedBlock(BlockBehaviour.Properties.of().strength(1.0f).sound(SoundType.WOOD))
    );

    public static final DeferredBlock<BiomassDryerBlock> BIOMASS_DRYER = BLOCKS.register(
            "biomass_dryer",
            () -> new BiomassDryerBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL))
    );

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
