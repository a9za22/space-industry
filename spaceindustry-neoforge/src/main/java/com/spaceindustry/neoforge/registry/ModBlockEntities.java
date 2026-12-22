package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.MachineBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SpaceIndustryMod.MOD_ID);

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MachineBlockEntity>> BURNER_CORE =
            BLOCK_ENTITIES.register("burner_core",
                    () -> BlockEntityType.Builder.of(MachineBlockEntity::new, ModBlocks.BURNER_CORE.get()).build(null));

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MachineBlockEntity>> PROCESSOR =
            BLOCK_ENTITIES.register("processor", () -> BlockEntityType.Builder.of(MachineBlockEntity::new,
                    ModBlocks.SMELTING_BENCH.get(), ModBlocks.CROP_BED.get(), ModBlocks.BIOMASS_DRYER.get()).build(null));

    private ModBlockEntities() {
    }
}
