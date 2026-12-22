package com.spaceindustry.neoforge.block.components;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Condenser bank: rejects low-pressure steam latent heat into its cold room and
 * exposes a drain-only condensate port out of shared {@code M_cond}.
 */
public class CondenserBankBlock extends Block implements EntityBlock, IHaveGoggleInformation {
    public CondenserBankBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CondenserBankBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        ComponentLifecycle.onBlockRemoved(state, level, pos, newState, moved);
        super.onRemove(state, level, pos, newState, moved);
    }
}
