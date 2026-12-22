package com.spaceindustry.neoforge.block;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stage 1 anchor block entity for burner cores (full fuel loop arrives in Stage 2).
 */
public class BurnerCoreBlockEntity extends BlockEntity {
    public BurnerCoreBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.BURNER_CORE.get(), pos, state);
    }
}
