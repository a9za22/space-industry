package com.spaceindustry.neoforge.registry;

import com.spaceindustry.neoforge.SpaceIndustryMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SpaceIndustryMod.MOD_ID);

    // v0.4 black-box machine block entities retired; Phase-1 component BEs are
    // registered by Task 7 under their own single-responsibility types.

    private ModBlockEntities() {
    }
}
