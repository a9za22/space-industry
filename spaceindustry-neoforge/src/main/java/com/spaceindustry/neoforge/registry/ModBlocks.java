package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.MachineBlock;
import com.spaceindustry.neoforge.block.HeatGrilleBlock;
import com.spaceindustry.neoforge.block.ThermalDuctBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(SpaceIndustryMod.MOD_ID);

    public static final DeferredBlock<MachineBlock> BURNER_CORE = BLOCKS.register(
            "burner_core",
            () -> new MachineBlock(BlockBehaviour.Properties.of().noOcclusion().strength(3.0f).sound(SoundType.METAL).lightLevel(s -> s.getValue(MachineBlock.ACTIVE) ? 10 : 0))
    );

    public static final DeferredBlock<MachineBlock> SMELTING_BENCH = BLOCKS.register(
            "smelting_bench",
            () -> new MachineBlock(BlockBehaviour.Properties.of().noOcclusion().strength(2.5f).sound(SoundType.STONE))
    );

    public static final DeferredBlock<MachineBlock> CROP_BED = BLOCKS.register(
            "crop_bed",
            () -> new MachineBlock(BlockBehaviour.Properties.of().noOcclusion().strength(1.0f).sound(SoundType.WOOD))
    );

    public static final DeferredBlock<MachineBlock> BIOMASS_DRYER = BLOCKS.register(
            "biomass_dryer",
            () -> new MachineBlock(BlockBehaviour.Properties.of().noOcclusion().strength(2.5f).sound(SoundType.METAL))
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
