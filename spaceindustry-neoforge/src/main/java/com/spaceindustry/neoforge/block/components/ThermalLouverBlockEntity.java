package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * Kinetic louver BE: reads propagated shaft speed or redstone analog signal and
 * writes the continuous {@code OPENING} blockstate; falls back to manual state
 * when neither driver is active.
 */
public class ThermalLouverBlockEntity extends KineticBlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public ThermalLouverBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.THERMAL_LOUVER.get(), pos, state);
    }

    @Override
    public void addBehaviours(List<com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour> behaviours) {
    }

    @Override
    public void tick() {
        super.tick();
        if (!tornDown && level != null && !level.isClientSide) {
            updateOpeningFromDrivers();
        }
    }

    /**
     * Recomputes OPENING from the active driver (shaft RPM or redstone analog
     * signal). Returns the current opening percentage; manual mode leaves the
     * blockstate untouched.
     */
    public int updateOpeningFromDrivers() {
        if (tornDown || level == null || level.isClientSide) {
            return getBlockState().hasProperty(ThermalLouverBlock.OPENING)
                    ? getBlockState().getValue(ThermalLouverBlock.OPENING) : 0;
        }
        BlockState state = getBlockState();
        if (!(state.getBlock() instanceof ThermalLouverBlock)) {
            return 0;
        }
        int current = state.getValue(ThermalLouverBlock.OPENING);
        float rpm = Math.abs(getSpeed());
        int signal = level.getBestNeighborSignal(worldPosition);
        int desired;
        if (rpm > 1e-3f) {
            desired = ThermalLouverBlock.openingFromRpm(rpm);
        } else if (signal > 0) {
            desired = ThermalLouverBlock.openingFromRedstone(signal);
        } else {
            return current;
        }
        if (desired != current) {
            level.setBlock(worldPosition, state.setValue(ThermalLouverBlock.OPENING, desired), Block.UPDATE_CLIENTS);
            if (level instanceof ServerLevel server) {
                RoomWorldManager.get(server).updateLouverOpening(worldPosition, desired / 100.0);
            }
        }
        return desired;
    }

    @Override
    public void teardownOnce() {
        tornDown = true;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
    }

    /**
     * Louver state is already client-local (synced blockstate OPENING + Create
     * shaft speed), so the synced goggle helper shares the exact same path.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        BlockState state = getBlockState();
        int opening = state.hasProperty(ThermalLouverBlock.OPENING)
                ? state.getValue(ThermalLouverBlock.OPENING) : 0;
        float rpm = getSpeed();
        int signal = level != null ? level.getBestNeighborSignal(worldPosition) : 0;
        String driver = Math.abs(rpm) > 1e-3f ? "旋转轴 " + String.format("%.1f", rpm) + " RPM"
                : signal > 0 ? "红石信号 " + signal : "手动";
        tooltip.add(Component.literal("机械风门 · 开度 " + opening + "% · 驱动: " + driver));
        return true;
    }
}
