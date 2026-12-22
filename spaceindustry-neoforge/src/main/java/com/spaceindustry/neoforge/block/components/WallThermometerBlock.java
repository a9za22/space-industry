package com.spaceindustry.neoforge.block.components;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Wall-mounted analog thermometer with redstone comparator output proportional
 * to room temperature ratio (ambient 20 C -> 0, >=150 C -> 15).
 */
public class WallThermometerBlock extends Block implements EntityBlock, IHaveGoggleInformation {
    public static final double MIN_RATIO_TEMP_C = 20.0;
    public static final double MAX_RATIO_TEMP_C = 150.0;

    public WallThermometerBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WallThermometerBlockEntity(pos, state);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        ComponentLifecycle.onBlockRemoved(state, level, pos, newState, moved);
        super.onRemove(state, level, pos, newState, moved);
    }

    @Override
    protected boolean hasAnalogOutputSignal(BlockState state) {
        return true;
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos) {
        return analogOutputForTempC(ComponentLifecycle.roomTempC(level, pos));
    }

    /**
     * Monotonic comparator output 0..15 for room temperature ratio in
     * [MIN_RATIO_TEMP_C, MAX_RATIO_TEMP_C].
     */
    public static int analogOutputForTempC(double tempC) {
        if (!Double.isFinite(tempC)) {
            return 0;
        }
        double ratio = (tempC - MIN_RATIO_TEMP_C) / (MAX_RATIO_TEMP_C - MIN_RATIO_TEMP_C);
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        return (int) Math.round(ratio * 15.0);
    }
}
