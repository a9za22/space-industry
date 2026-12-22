package com.spaceindustry.neoforge.block;

import com.spaceindustry.neoforge.state.RoomWorldManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

public class HeatGrilleBlock extends Block {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty OPENING = IntegerProperty.create("opening", 0, 10);

    public HeatGrilleBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.EAST)
                .setValue(OPENING, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPENING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hitResult) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        int current = state.getValue(OPENING);
        int next = player.isShiftKeyDown() ? Math.max(0, current - 1) : Math.min(10, current + 1);
        if (!level.isClientSide && level instanceof ServerLevel serverLevel) {
            if (next != current) {
                level.setBlock(pos, state.setValue(OPENING, next), Block.UPDATE_ALL);
                RoomWorldManager.get(serverLevel).onGrilleAdjusted(pos);
            }
            player.displayClientMessage(Component.literal("换热格栅开度: " + (next * 10) + "%"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static void setOpeningSteps(Level level, BlockPos pos, int steps) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof HeatGrilleBlock) {
            int clamped = Math.max(0, Math.min(10, steps));
            level.setBlock(pos, state.setValue(OPENING, clamped), Block.UPDATE_ALL);
            if (level instanceof ServerLevel serverLevel) {
                RoomWorldManager.get(serverLevel).onGrilleAdjusted(pos);
            }
        }
    }

    public static double getOpeningFraction(BlockState state) {
        if (state.getBlock() instanceof HeatGrilleBlock) {
            return state.getValue(OPENING) / 10.0;
        }
        return 0.0;
    }
}
