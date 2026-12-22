package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import com.spaceindustry.neoforge.block.BurnerCoreBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SpaceIndustryMod.MOD_ID);

    @SuppressWarnings("DataFlowIssue")
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BurnerCoreBlockEntity>> BURNER_CORE =
            BLOCK_ENTITIES.register("burner_core",
                    () -> BlockEntityType.Builder.of(BurnerCoreBlockEntity::new, ModBlocks.BURNER_CORE.get()).build(null));

    private ModBlockEntities() {
    }
}
