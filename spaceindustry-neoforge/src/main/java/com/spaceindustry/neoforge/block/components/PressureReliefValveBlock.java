package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Pressure relief whistle valve: automatically vents high-pressure steam when
 * {@code P_high} exceeds its adjustable setpoint (right-click steps +50 kPa,
 * sneak right-click steps -50 kPa).
 */
public class PressureReliefValveBlock extends Block implements EntityBlock, IHaveGoggleInformation {
    public PressureReliefValveBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PressureReliefValveBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (lvl, pos, st, be) -> {
            if (be instanceof PressureReliefValveBlockEntity valve) {
                valve.serverTick();
            }
        };
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        ComponentLifecycle.onBlockRemoved(state, level, pos, newState, moved);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (!player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level instanceof ServerLevel server
                && level.getBlockEntity(pos) instanceof PressureReliefValveBlockEntity valve) {
            double updated = valve.adjustSetpoint(player.isShiftKeyDown());
            player.displayClientMessage(
                    Component.literal("泄压阀设定值: " + Math.round(updated) + " kPa"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
