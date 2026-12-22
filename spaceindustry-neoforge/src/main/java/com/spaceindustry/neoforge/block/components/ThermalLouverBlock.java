package com.spaceindustry.neoforge.block.components;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.KineticBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Thermal louver (upgraded heat grille): continuous 0..100% opening embedded in
 * a wall. Driven by a Create rotational shaft (RPM 0..256 -> 0..100%) or an
 * analog redstone signal (0..15 -> 0..100%), with empty-hand/sneak manual
 * nudges when neither driver is present. Holding the engineering analyzer (or
 * any item) never toggles it.
 */
public class ThermalLouverBlock extends KineticBlock implements EntityBlock, IHaveGoggleInformation {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty OPENING = IntegerProperty.create("opening", 0, 100);
    public static final int MANUAL_STEP = 10;
    public static final float MAX_DRIVE_RPM = 256.0f;

    public ThermalLouverBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.EAST)
                .setValue(OPENING, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING, OPENING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face.getAxis() == state.getValue(FACING).getAxis();
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ThermalLouverBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return (lvl, pos, st, be) -> {
            if (be instanceof ThermalLouverBlockEntity louver) {
                louver.tick();
            }
        };
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        ComponentLifecycle.onBlockRemoved(state, level, pos, newState, moved);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        // Only an empty hand may nudge the louver; holding the engineering
        // analyzer (or any item) must never toggle it.
        if (!player.getMainHandItem().isEmpty()) {
            return InteractionResult.PASS;
        }
        int current = state.getValue(OPENING);
        int next = player.isShiftKeyDown()
                ? Math.max(0, current - MANUAL_STEP)
                : Math.min(100, current + MANUAL_STEP);
        if (!level.isClientSide && level instanceof ServerLevel server) {
            if (next != current) {
                level.setBlock(pos, state.setValue(OPENING, next), Block.UPDATE_ALL);
                com.spaceindustry.neoforge.state.RoomWorldManager.get(server).onGrilleAdjusted(pos);
            }
            player.displayClientMessage(Component.literal("机械风门开度: " + next + "%"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    public static double getOpeningFraction(BlockState state) {
        if (state.getBlock() instanceof ThermalLouverBlock) {
            return state.getValue(OPENING) / 100.0;
        }
        return 0.0;
    }

    public static int openingFromRpm(float rpm) {
        if (!Float.isFinite(rpm) || Math.abs(rpm) <= 1e-3f) {
            return 0;
        }
        double fraction = Math.abs(rpm) / MAX_DRIVE_RPM;
        return clampPercent((int) Math.round(Math.min(1.0, fraction) * 100.0));
    }

    public static int openingFromRedstone(int signal) {
        int clamped = Math.max(0, Math.min(15, signal));
        if (clamped == 0) {
            return 0;
        }
        return clampPercent((int) Math.round(clamped * 100.0 / 15.0));
    }

    private static int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }
}
