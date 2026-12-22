package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.neoforge.compat.create.fan.HotAirFanProcessingType;
import com.spaceindustry.neoforge.compat.create.fan.ThermalAirCurrentAdapter;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.spaceindustry.neoforge.state.RoomWorldManager;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Kinetic louver BE: reads propagated shaft speed or redstone analog signal and
 * writes the continuous {@code OPENING} blockstate; falls back to manual state
 * when neither driver is active.
 */
public class ThermalLouverBlockEntity extends KineticBlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;
    private boolean hadExternalDriver;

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
        boolean externalDriverActive = rpm > 1e-3f || signal > 0;
        int desired;
        if (externalDriverActive) {
            if (!hadExternalDriver) {
                hadExternalDriver = true;
                setChanged();
            }
            desired = rpm > 1e-3f
                    ? ThermalLouverBlock.openingFromRpm(rpm)
                    : ThermalLouverBlock.openingFromRedstone(signal);
        } else {
            if (!hadExternalDriver) {
                // Manual-only nudges hold their opening when no driver is present.
                return current;
            }
            // T7-2: a shaft/redstone-driven louver whose driver disappears closes
            // immediately to 0% and clears the persisted external-driver flag.
            hadExternalDriver = false;
            setChanged();
            desired = 0;
        }
        if (desired != current) {
            BlockState nextState = state.setValue(ThermalLouverBlock.OPENING, desired);
            level.setBlock(worldPosition, nextState, Block.UPDATE_CLIENTS);
            if (level instanceof ServerLevel server) {
                RoomWorldManager.get(server).updateLouverOpening(worldPosition, desired / 100.0);
            }
            if ((current <= 0) != (desired <= 0)) {
                ThermalAirCurrentAdapter.onLouverOpeningChanged(
                        level, worldPosition, nextState, current, desired);
            }
        }
        return desired;
    }

    /** Whether the louver was last driven by an external shaft/redstone source. */
    public boolean hadExternalDriver() {
        return hadExternalDriver;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putBoolean("HadExternalDriver", hadExternalDriver);
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        hadExternalDriver = tag.getBoolean("HadExternalDriver");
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
        tooltip.add(Component.literal(HotAirFanProcessingType.TOOLTIP_LINE));
        return true;
    }
}
