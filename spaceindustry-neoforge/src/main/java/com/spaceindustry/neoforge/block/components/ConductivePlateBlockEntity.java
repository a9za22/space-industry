package com.spaceindustry.neoforge.block.components;

import com.spaceindustry.core.config.SimParams;
import com.spaceindustry.neoforge.network.ClientVisualSyncHandler;
import com.spaceindustry.neoforge.registry.ModBlockEntities;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class ConductivePlateBlockEntity extends BlockEntity
        implements IHaveGoggleInformation, ComponentLifecycle.Teardownable {
    private boolean tornDown;

    public ConductivePlateBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.CONDUCTIVE_PLATE.get(), pos, state);
    }

    public void serverTick() {
        if (tornDown || level == null || level.isClientSide) {
            return;
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        BlackbodyGlow.updateIfChanged(level, worldPosition, tempC);
    }

    @Override
    public void teardownOnce() {
        tornDown = true;
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (level != null && level.isClientSide) {
            return addSyncedGoggleTooltip(tooltip, isPlayerSneaking);
        }
        double tempC = ComponentLifecycle.roomTempC(level, worldPosition);
        appendPlateLines(tooltip, tempC);
        return true;
    }

    /**
     * Client-side (or GameTest-invoked) goggle rendering from the synced room
     * temperature plus the synced {@code BLACKBODY_LEVEL} blockstate.
     */
    public boolean addSyncedGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        double tempC = level == null
                ? SimParams.defaults().ambientTempC()
                : ClientVisualSyncHandler.roomTempC(
                        level.dimension(), worldPosition, SimParams.defaults().ambientTempC());
        appendPlateLines(tooltip, tempC);
        return true;
    }

    private void appendPlateLines(List<Component> tooltip, double tempC) {
        BlockState state = getBlockState();
        int glowLevel = state != null && state.hasProperty(BlackbodyGlow.BLACKBODY_LEVEL)
                ? state.getValue(BlackbodyGlow.BLACKBODY_LEVEL)
                : BlackbodyGlow.levelForTempC(tempC);
        tooltip.add(Component.literal(String.format("定向导热板 · 表面 %.2f°C · 黑体亮度 %d",
                tempC, glowLevel)));
    }
}
